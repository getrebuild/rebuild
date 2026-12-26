/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.AiBotException;
import com.rebuild.core.aibot2.Config;
import com.rebuild.utils.CommonsUtils;
import com.vladsch.flexmark.ast.Image;
import com.vladsch.flexmark.util.ast.Node;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.tika.exception.TikaException;
import org.apache.tika.exception.WriteLimitReachedException;
import org.apache.tika.extractor.EmbeddedDocumentExtractor;
import org.apache.tika.extractor.ParsingEmbeddedDocumentExtractor;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.metadata.TikaPagedText;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.apache.tika.sax.BodyContentHandler;
import org.apache.tika.sax.ToXMLContentHandler;
import org.apache.tika.sax.WriteOutContentHandler;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.rebuild.core.aibot2.vector.VectorData.NN;

/**
 * 解析文档正文，并提取其中可识别的内嵌图片。
 *
 * @author Zixin
 * @since 2026/11/29
 */
@Slf4j
class DocumentContentParser {

    private static final int MAX_EMBEDDED_IMAGES = 20;
    private static final int MAX_BATCH_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final int VISION_BATCH_SIZE = 4;

    private final AibotFileSupport fileSupport;
    private final File imagesDir;

    DocumentContentParser(AibotFileSupport fileSupport) {
        this(fileSupport, null);
    }

    DocumentContentParser(AibotFileSupport fileSupport, File imagesDir) {
        this.fileSupport = fileSupport;
        this.imagesDir = imagesDir;
    }

    /**
     * 解析文件正文及图片内容。
     *
     * @param file
     * @param mimeType
     * @return
     * @throws IOException
     * @throws TikaException
     * @throws SAXException
     */
    ParsedContent parse(File file, String mimeType) throws IOException, TikaException, SAXException {
        final boolean visionAvailable = fileSupport.visionAvailable();
        if (!visionAvailable && imagesDir == null) {
            return new ParsedContent(Config.TIKA.parseToString(file.toPath()).trim(), true, 0);
        }

        EmbeddedImages embeddedImages = new EmbeddedImages();
        try {
            String body = parseDocument(file, mimeType, embeddedImages);
            if (imagesDir != null && "application/pdf".equals(mimeType)) {
                String pagedBody = parsePdfPages(file);
                if (StringUtils.isNotBlank(pagedBody)) body = pagedBody;
            }
            if (isMarkdown(file, mimeType)) {
                captureMarkdownImages(body, embeddedImages);
            }

            normalizeEmbeddedImages(embeddedImages);
            filterEmbeddedImages(embeddedImages);
            boolean persisted = persistImages(embeddedImages);

            if (embeddedImages.items.isEmpty() && embeddedImages.failures.isEmpty()) {
                if (visionAvailable && StringUtils.isBlank(body) && "application/pdf".equals(mimeType)) {
                    return new ParsedContent(parsePdfWithAI(file), true, 0);
                }
                return new ParsedContent(body, true, 0);
            }

            if (!visionAvailable) {
                writeImagesManifest(embeddedImages);
                String content = body;
                if (StringUtils.isBlank(content)) {
                    content = "文档包含 " + embeddedImages.found
                            + " 张图片（未配置视觉模型，未生成图片描述）";
                    if (!embeddedImages.failures.isEmpty()) {
                        content += "，其中 " + embeddedImages.failures.size() + " 张读取失败";
                    }
                    if (embeddedImages.skipped > 0) {
                        content += "，另有 " + embeddedImages.skipped + " 张超过单文档上限未处理";
                    }
                    if (!persisted) {
                        content += "，图片保存失败";
                    }
                }
                return new ParsedContent(content, embeddedImages.complete && persisted, 0);
            }

            ImageResult imageResult = describeEmbeddedImages(embeddedImages);
            writeImagesManifest(embeddedImages);
            String content = mergeContentAndImages(body, imageResult.text,
                    imagesDir == null ? VectorData.MAX_VECTOR_LENGTH : VectorData.MAX_DOCUMENT_LENGTH);
            boolean complete = imageResult.complete && persisted;

            if (StringUtils.isBlank(body)
                    && "application/pdf".equals(mimeType) && imageResult.successCount == 0) {
                content = parsePdfWithAI(file);
                complete = StringUtils.isNotBlank(content);
            }
            return new ParsedContent(content, complete, imageResult.successCount);

        } finally {
            embeddedImages.cleanup();
        }
    }

    /**
     * 解析正文并收集 Tika 回调的内嵌图片。图片回调只落盘，模型请求在解析结束后执行。
     */
    private String parseDocument(File file, String mimeType, EmbeddedImages embeddedImages)
            throws IOException, TikaException, SAXException {
        Parser parser = Config.TIKA.getParser();
        Metadata metadata = new Metadata();
        metadata.set(Metadata.CONTENT_TYPE, mimeType);
        WriteOutContentHandler output = new WriteOutContentHandler(Config.TIKA.getMaxStringLength());
        ContentHandler handler;
        ToXMLContentHandler xml = null;
        if (OfficeMarkdownConverter.isOfficeDocument(mimeType)) {
            xml = new ToXMLContentHandler("UTF-8");
            handler = new WriteOutContentHandler(xml, Config.TIKA.getMaxStringLength());
        } else {
            handler = new BodyContentHandler(output);
        }
        ParseContext context = new ParseContext();
        context.set(Parser.class, parser);

        PDFParserConfig pdfConfig = new PDFParserConfig();
        pdfConfig.setExtractInlineImages(true);
        pdfConfig.setExtractUniqueInlineImagesOnly(false);
        context.set(PDFParserConfig.class, pdfConfig);

        ParsingEmbeddedDocumentExtractor delegate = new ParsingEmbeddedDocumentExtractor(context);
        context.set(EmbeddedDocumentExtractor.class, new EmbeddedDocumentExtractor() {
            @Override
            public boolean shouldParseEmbedded(Metadata embeddedMetadata) {
                return true;
            }

            @Override
            public void parseEmbedded(InputStream stream, ContentHandler embeddedHandler,
                                      Metadata embeddedMetadata, boolean outputHtml)
                    throws SAXException, IOException {
                if (!isEmbeddedImage(embeddedMetadata)) {
                    delegate.parseEmbedded(stream, embeddedHandler, embeddedMetadata, outputHtml);
                    return;
                }
                captureEmbeddedImage(stream, embeddedMetadata, embeddedImages);
            }
        });

        try (InputStream stream = TikaInputStream.get(file, metadata)) {
            parser.parse(stream, handler, metadata, context);
        } catch (SAXException e) {
            if (!WriteLimitReachedException.isWriteLimitReached(e)) {
                throw new TikaException("Unexpected SAX processing failure", e);
            }
        }
        return xml == null
                ? output.toString().trim()
                : StringUtils.defaultString(OfficeMarkdownConverter.convert(xml.toString())).trim();
    }

    private static boolean isEmbeddedImage(Metadata metadata) {
        String contentType = metadata.get(Metadata.CONTENT_TYPE);
        if (contentType == null || !contentType.startsWith("image/")) return false;
        String resourceType = metadata.get(TikaCoreProperties.EMBEDDED_RESOURCE_TYPE);
        return !"THUMBNAIL".equalsIgnoreCase(resourceType)
                && !"ATTACHMENT".equalsIgnoreCase(resourceType);
    }

    private void captureEmbeddedImage(InputStream stream, Metadata metadata, EmbeddedImages embeddedImages) {
        embeddedImages.found++;
        String label = embeddedImageLabel(metadata, embeddedImages.found);
        if (embeddedImages.found > MAX_EMBEDDED_IMAGES) {
            embeddedImages.skipped++;
            embeddedImages.complete = false;
            IOUtils.closeQuietly(stream);
            return;
        }

        File tempFile = null;
        try (InputStream input = stream) {
            String extension = imageExtension(metadata.get(Metadata.CONTENT_TYPE),
                    metadata.get(TikaCoreProperties.RESOURCE_NAME_KEY));
            tempFile = fileSupport.createTempFile("kb-img-" + CommonsUtils.randomHex() + extension);
            try (OutputStream output = Files.newOutputStream(tempFile.toPath())) {
                AibotFileSupport.copyWithLimit(input, output);
            }
            if (tempFile.length() == 0) throw new IOException("Empty embedded image");
            embeddedImages.tempFiles.add(tempFile);
            String name = embeddedImageName(metadata);
            embeddedImages.items.add(new EmbeddedImage(tempFile, label, embeddedImages.found, name,
                    metadata.getInt(TikaPagedText.PAGE_NUMBER)));
        } catch (Exception e) {
            FileUtils.deleteQuietly(tempFile);
            embeddedImages.failures.add(label + "未识别，图片读取失败");
            embeddedImages.complete = false;
            log.warn("Failed to read embedded image : {}", label, e);
        }
    }

    /**
     * 丢弃无信息量的装饰图与内容重复图，避免落盘、占用视觉模型请求并误展示给用户。
     */
    private void filterEmbeddedImages(EmbeddedImages embeddedImages) {
        List<EmbeddedImage> kept = new ArrayList<>();
        List<AibotFileSupport.ImageInfo> infos = new ArrayList<>();
        for (EmbeddedImage item : embeddedImages.items) {
            if (item.file == null) continue;
            AibotFileSupport.ImageInfo info = AibotFileSupport.analyzeImage(item.file);
            if (info == null || !info.useful) continue;

            boolean duplicate = false;
            for (AibotFileSupport.ImageInfo existed : infos) {
                if (AibotFileSupport.isDuplicate(info, existed)) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) {
                log.info("Skip duplicate embedded image : {} ({})", item.label, item.file.getName());
                continue;
            }
            infos.add(info);
            kept.add(item);
        }
        embeddedImages.items.clear();
        embeddedImages.items.addAll(kept);
    }

    /**
     * 将已归一化的图片复制到知识库图片目录，文件名为图片序号。
     */
    private boolean persistImages(EmbeddedImages embeddedImages) {
        if (imagesDir == null || CollectionUtils.isEmpty(embeddedImages.items)) return true;

        try {
            FileUtils.forceMkdir(imagesDir);
        } catch (IOException e) {
            log.error("Failed to create knowledge images directory : {}", imagesDir, e);
            return false;
        }

        boolean success = true;
        for (EmbeddedImage item : embeddedImages.items) {
            if (item.file == null || !item.file.isFile()) {
                success = false;
                continue;
            }
            try {
                String extension = imageExtension(Config.TIKA.detect(item.file), item.file.getName());
                String name = AibotFileSupport.safeImageName(item.name);
                String filename = item.index + (StringUtils.isBlank(name) ? "" : "_" + name);
                item.persistedName = filename + extension;
                FileUtils.copyFile(item.file, new File(imagesDir, item.persistedName));
            } catch (IOException e) {
                success = false;
                log.warn("Failed to persist image : {}", item.label, e);
            }
        }
        return success;
    }

    private void writeImagesManifest(EmbeddedImages embeddedImages) {
        if (imagesDir == null || CollectionUtils.isEmpty(embeddedImages.items)) return;
        JSONArray entries = new JSONArray();
        for (EmbeddedImage item : embeddedImages.items) {
            if (StringUtils.isBlank(item.persistedName)) continue;
            JSONObject entry = new JSONObject();
            entry.put("file", item.persistedName);
            entry.put("description", StringUtils.defaultString(item.description));
            if (item.pageNumber != null && item.pageNumber > 0) entry.put("page", item.pageNumber);
            entries.add(entry);
        }
        if (!entries.isEmpty()) AibotFileSupport.writeImagesManifest(imagesDir, entries);
    }

    private static boolean isMarkdown(File file, String mimeType) {
        if (mimeType != null && mimeType.toLowerCase().contains("markdown")) return true;
        String extension = FilenameUtils.getExtension(file.getName()).toLowerCase();
        return "md".equals(extension) || "markdown".equals(extension);
    }

    /**
     * Markdown 图片是外链而非内嵌资源，只处理可下载的绝对 HTTP(S) 地址。
     */
    private void captureMarkdownImages(String body, EmbeddedImages embeddedImages) {
        if (StringUtils.isBlank(body)) return;

        Node document = com.vladsch.flexmark.parser.Parser.builder().build().parse(body);
        List<Image> imageNodes = new ArrayList<>();
        collectMarkdownImages(document, imageNodes);
        for (Image image : imageNodes) {
            String url = image.getUrl().toString().trim();
            if (!CommonsUtils.isExternalUrl(url)) continue;
            captureMarkdownImage(url, image.getText().toString(), embeddedImages);
        }
    }

    private static void collectMarkdownImages(Node parent, List<Image> result) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Image) result.add((Image) child);
            collectMarkdownImages(child, result);
        }
    }

    private void captureMarkdownImage(String url, String altText, EmbeddedImages embeddedImages) {
        if (embeddedImages.markdownUrls.contains(url)) return;

        embeddedImages.found++;
        String name = markdownImageName(url, altText);
        String label = "文档图片（" + name + "）";
        if (embeddedImages.found > MAX_EMBEDDED_IMAGES) {
            embeddedImages.skipped++;
            embeddedImages.complete = false;
            return;
        }

        File tempFile = null;
        try {
            String path = markdownImagePath(url);
            tempFile = fileSupport.createTempFile("kb-img-" + CommonsUtils.randomHex()
                    + imageExtension(null, path));
            fileSupport.downloadImage(url, tempFile);
            if (tempFile.length() == 0) throw new IOException("Empty markdown image");
            embeddedImages.tempFiles.add(tempFile);
            embeddedImages.items.add(new EmbeddedImage(tempFile, label, embeddedImages.found, name, null));
            embeddedImages.markdownUrls.add(url);
        } catch (Exception e) {
            FileUtils.deleteQuietly(tempFile);
            embeddedImages.failures.add(label + "未识别，图片下载失败");
            embeddedImages.complete = false;
            log.warn("Failed to download markdown image : {}", label, e);
        }
    }

    private static String markdownImageName(String url, String altText) {
        String name = StringUtils.trimToEmpty(altText);
        if (StringUtils.isBlank(name)) {
            String path = markdownImagePath(url);
            name = FilenameUtils.getName(StringUtils.defaultString(path));
        }
        if (StringUtils.isBlank(name)) {
            try {
                name = new URL(url).getHost();
            } catch (MalformedURLException ignored) {
            }
        }
        if (StringUtils.isBlank(name)) name = "Markdown图片";
        name = name.replaceAll("[\\r\\n\\t]+", " ");
        if (name.length() > 120) name = name.substring(0, 120);
        return name;
    }

    private static String markdownImagePath(String url) {
        try {
            return new URL(url).getPath();
        } catch (MalformedURLException e) {
            return null;
        }
    }

    private static String embeddedImageLabel(Metadata metadata, int index) {
        String resourceName = embeddedImageName(metadata);
        if (StringUtils.isBlank(resourceName)) resourceName = "图片" + index;
        resourceName = resourceName.replaceAll("[\\r\\n\\t]+", " ");
        if (resourceName.length() > 120) resourceName = resourceName.substring(0, 120);
        Integer pageNumber = metadata.getInt(TikaPagedText.PAGE_NUMBER);
        if (pageNumber != null) return "第" + pageNumber + "页图片（" + resourceName + "）";
        return "文档图片（" + resourceName + "）";
    }

    private static String embeddedImageName(Metadata metadata) {
        return StringUtils.trimToEmpty(metadata.get(TikaCoreProperties.RESOURCE_NAME_KEY));
    }

    private static String imageExtension(String contentType, String resourceName) {
        if (contentType != null) {
            switch (contentType) {
                case "image/png": return ".png";
                case "image/jpeg": return ".jpg";
                case "image/gif": return ".gif";
                case "image/bmp": return ".bmp";
                case "image/tiff": return ".tiff";
                case "image/webp": return ".webp";
                case "image/svg+xml": return ".svg";
                default: break;
            }
        }
        String extension = FilenameUtils.getExtension(StringUtils.defaultString(resourceName)).toLowerCase();
        switch (extension) {
            case "png": case "jpg": case "jpeg": case "gif": case "bmp":
            case "tif": case "tiff": case "webp": case "svg":
                return "." + extension;
            default:
                return ".img";
        }
    }

    /**
     * 归一化内嵌图片，失败项记录并标记结果不完整。
     */
    private void normalizeEmbeddedImages(EmbeddedImages embeddedImages) {
        for (EmbeddedImage item : embeddedImages.items) {
            File normalized = fileSupport.normalizeImage(item.file, embeddedImages.tempFiles);
            if (normalized == null) {
                embeddedImages.failures.add(item.label + "未识别，图片格式不受支持或压缩失败");
                embeddedImages.complete = false;
                item.file = null;
            } else {
                item.file = normalized;
            }
        }
    }

    /**
     * 将内嵌图片分批送视觉模型，并生成带来源标记的文本。
     */
    private ImageResult describeEmbeddedImages(EmbeddedImages embeddedImages) {
        StringBuilder section = new StringBuilder("文档图片内容");
        boolean complete = embeddedImages.complete;
        int successCount = 0;
        List<EmbeddedImage> batch = new ArrayList<>();
        long batchBytes = 0;

        if (embeddedImages.skipped > 0) {
            section.append(NN).append("- 另有").append(embeddedImages.skipped)
                    .append("张图片未识别，超过单文档图片数量上限");
        }

        for (EmbeddedImage item : embeddedImages.items) {
            if (item.file == null) continue;
            if (!batch.isEmpty() && (batch.size() >= VISION_BATCH_SIZE
                    || batchBytes + item.file.length() > MAX_BATCH_IMAGE_BYTES)) {
                if (describeImageBatch(batch, section)) successCount += batch.size();
                else complete = false;
                batch.clear();
                batchBytes = 0;
            }
            batch.add(item);
            batchBytes += item.file.length();
        }
        if (!batch.isEmpty()) {
            if (describeImageBatch(batch, section)) successCount += batch.size();
            else complete = false;
        }

        for (String failure : embeddedImages.failures) {
            section.append(NN).append("- ").append(failure);
        }
        return new ImageResult(section.toString(), complete, successCount);
    }

    private boolean describeImageBatch(List<EmbeddedImage> batch, StringBuilder section) {
        List<File> files = new ArrayList<>();
        StringBuilder prompt = new StringBuilder("以下图片来自同一份文档，请按图片顺序分别描述。")
                .append("每条描述前标注对应图片编号（与下文列出的编号一致），重点提取所有可见的文字、数据、表格、截图和界面元素，不要合并成一段。");
        for (EmbeddedImage item : batch) {
            files.add(item.file);
            prompt.append(NN).append("图片").append(item.index).append("来源：").append(item.label);
        }
        try {
            String description = fileSupport.describeImagesWithAI(files, prompt.toString());
            if (StringUtils.isBlank(description)) throw new AiBotException("图片识别返回内容为空");
            assignImageDescriptions(batch, description.trim());
            for (EmbeddedImage item : batch) {
                section.append(NN);
                if (imagesDir != null && item.pageNumber != null) {
                    section.append(String.format(VectorData.SOURCE_PAGE_MARKER, item.pageNumber)).append(NN);
                }
                section.append("图片").append(item.index).append("（").append(item.label).append("）")
                        .append(NN).append(item.description);
            }
            return true;
        } catch (Exception e) {
            log.warn("Failed to describe embedded image batch : {}", e.getMessage());
            for (EmbeddedImage item : batch) {
                section.append(NN).append("图片").append(item.index).append("（").append(item.label)
                        .append("）未识别，视觉模型请求失败");
            }
            return false;
        }
    }

    /**
     * 按视觉返回文本中的「图片N」编号拆分描述；拆分不到时该批共用整段描述。
     */
    private static void assignImageDescriptions(List<EmbeddedImage> batch, String description) {
        Pattern pattern = Pattern.compile("(?m)^\\s*(?:#+\\s*)?(?:\\*\\*)?图片\\s*(\\d+)(?:\\*\\*)?\\s*[:：、.\\-]?\\s*");
        Matcher matcher = pattern.matcher(description);
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        List<Integer> indexes = new ArrayList<>();
        while (matcher.find()) {
            starts.add(matcher.start());
            ends.add(matcher.end());
            indexes.add(Integer.parseInt(matcher.group(1)));
        }

        Map<Integer, String> byIndex = new HashMap<>();
        for (int i = 0; i < starts.size(); i++) {
            int next = i + 1 < starts.size() ? starts.get(i + 1) : description.length();
            String text = description.substring(ends.get(i), next).trim();
            if (StringUtils.isNotBlank(text)) byIndex.put(indexes.get(i), text);
        }
        for (EmbeddedImage item : batch) {
            String text = byIndex.get(item.index);
            item.description = StringUtils.isNotBlank(text) ? text : description;
        }
    }

    /**
     * 合并正文与图片内容，并为图片区预留额度，避免长正文把图片全部截掉。
     */
    static String mergeContentAndImages(String body, String imageContent, int maxLength) {
        if (StringUtils.isBlank(imageContent)) return StringUtils.defaultString(body).trim();
        if (StringUtils.isBlank(body)) return imageContent.trim();

        int imageBudget = Math.min(imageContent.length(), maxLength * 2 / 3);
        int bodyBudget = maxLength - imageBudget - 2;
        if (bodyBudget < maxLength / 3) {
            bodyBudget = maxLength / 3;
            imageBudget = maxLength - bodyBudget - 2;
        }
        String bodyPart = body.length() > bodyBudget ? body.substring(0, bodyBudget) : body;
        String imagePart = imageContent.length() > imageBudget ? imageContent.substring(0, imageBudget) : imageContent;
        return bodyPart.trim() + NN + imagePart.trim();
    }

    /**
     * 按原始 PDF 页码提取文本并插入页码标记，供知识库记录 Wiki 页面来源页码。
     *
     * @param file
     * @return
     */
    private static String parsePdfPages(File file) {
        try (PDDocument document = PDDocument.load(file)) {
            int pages = document.getNumberOfPages();
            if (pages <= 0) return null;

            PDFTextStripper stripper = new PDFTextStripper();
            StringBuilder body = new StringBuilder();
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document).trim();
                if (StringUtils.isBlank(text)) continue;
                body.append(NN).append(String.format(VectorData.SOURCE_PAGE_MARKER, page))
                        .append(NN).append(text);
            }
            return body.length() == 0 ? null : body.toString().trim();
        } catch (Exception e) {
            log.warn("Failed to parse PDF pages : {}", file.getName(), e);
            return null;
        }
    }

    /**
     * 无可用内嵌图片时，按页渲染 PDF 再调用视觉模型。
     *
     * @param pdfFile
     * @return
     */
    String parsePdfWithAI(File pdfFile) {
        List<File> pageImages = renderPdfToImages(pdfFile);
        if (pageImages.isEmpty()) return null;
        try {
            return fileSupport.describeImagesWithAI(pageImages, AibotFileSupport.IMAGE_ASK);
        } finally {
            pageImages.forEach(FileUtils::deleteQuietly);
        }
    }

    /**
     * 将 PDF 页面渲染为图片文件
     *
     * @param pdfFile
     * @return
     */
    private List<File> renderPdfToImages(File pdfFile) {
        List<File> images = new ArrayList<>();
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PDFRenderer renderer = new PDFRenderer(document);
            int pages = document.getNumberOfPages();
            int failedPages = 0;
            for (int i = 0; i < pages; i++) {
                File tempFile = null;
                try {
                    BufferedImage image = renderer.renderImageWithDPI(i, 150, ImageType.RGB);
                    tempFile = fileSupport.createTempFile(CommonsUtils.randomHex() + ".png");
                    ImageIO.write(image, "png", tempFile);
                    images.add(tempFile);
                } catch (Exception e) {
                    failedPages++;
                    FileUtils.deleteQuietly(tempFile);
                    log.warn("Failed to render PDF page : {} page {}/{} : {}",
                            pdfFile.getName(), i + 1, pages, CommonsUtils.getRootMessage(e));
                }
            }
            if (failedPages > 0) {
                log.warn("PDF rendered with failed pages : {} {}/{}", pdfFile.getName(), failedPages, pages);
            }

        } catch (IOException e) {
            log.warn("Failed to load PDF for render : {}", pdfFile.getName(), e);
        }
        return images;
    }

    /**
     * 文档解析结果。
     */
    static class ParsedContent {
        final String text;
        final boolean complete;
        final int successCount;

        ParsedContent(String text, boolean complete, int successCount) {
            this.text = text;
            this.complete = complete;
            this.successCount = successCount;
        }
    }

    private static class EmbeddedImages {
        final List<EmbeddedImage> items = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final List<File> tempFiles = new ArrayList<>();
        final Set<String> markdownUrls = new HashSet<>();
        int found;
        int skipped;
        boolean complete = true;

        void cleanup() {
            tempFiles.forEach(FileUtils::deleteQuietly);
        }
    }

    private static class EmbeddedImage {
        File file;
        final String label;
        final int index;
        final String name;
        final Integer pageNumber;
        String persistedName;
        String description;

        EmbeddedImage(File file, String label, int index, String name, Integer pageNumber) {
            this.file = file;
            this.label = label;
            this.index = index;
            this.name = name;
            this.pageNumber = pageNumber;
        }
    }

    private static class ImageResult {
        final String text;
        final boolean complete;
        final int successCount;

        ImageResult(String text, boolean complete, int successCount) {
            this.text = text;
            this.complete = complete;
            this.successCount = successCount;
        }
    }
}
