/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.rebuild.core.aibot2.AiBotException;
import com.rebuild.core.aibot2.Config;
import com.rebuild.utils.CommonsUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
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
import org.apache.tika.sax.WriteOutContentHandler;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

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
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    /**
     * 图片落盘硬上限：允许超过视觉输入上限的图片先落盘再缩放，但防止异常文件无限写入临时目录
     */
    private static final int MAX_IMAGE_INPUT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_BATCH_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final int VISION_BATCH_SIZE = 4;
    private static final int MAX_IMAGE_PIXELS = 40_000_000;
    private static final int MAX_IMAGE_EDGE = 2048;

    private final AibotFileSupport fileSupport;

    DocumentContentParser(AibotFileSupport fileSupport) {
        this.fileSupport = fileSupport;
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
        if (!fileSupport.visionAvailable()) {
            return new ParsedContent(Config.TIKA.parseToString(file.toPath()).trim(), true, 0);
        }

        EmbeddedImages embeddedImages = new EmbeddedImages();
        try {
            String body = parseDocument(file, mimeType, embeddedImages);
            if (embeddedImages.items.isEmpty() && embeddedImages.failures.isEmpty()) {
                if (StringUtils.isBlank(body) && "application/pdf".equals(mimeType)) {
                    return new ParsedContent(parsePdfWithAI(file), true, 0);
                }
                return new ParsedContent(body, true, 0);
            }

            ImageResult imageResult = describeEmbeddedImages(embeddedImages);
            String content = mergeContentAndImages(body, imageResult.text);
            boolean complete = imageResult.complete;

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
        ContentHandler handler = new BodyContentHandler(output);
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
        return output.toString().trim();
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
                copyEmbeddedImage(input, output);
            }
            if (tempFile.length() == 0) throw new IOException("Empty embedded image");
            embeddedImages.tempFiles.add(tempFile);
            embeddedImages.items.add(new EmbeddedImage(tempFile, label, embeddedImages.found));
        } catch (Exception e) {
            FileUtils.deleteQuietly(tempFile);
            embeddedImages.failures.add(label + "未识别，图片读取失败");
            embeddedImages.complete = false;
            log.warn("Failed to read embedded image : {}", label, e);
        }
    }

    private static void copyEmbeddedImage(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > MAX_IMAGE_INPUT_BYTES) {
                throw new IOException("Embedded image exceeds size limit");
            }
            output.write(buffer, 0, read);
        }
    }

    private static String embeddedImageLabel(Metadata metadata, int index) {
        String resourceName = metadata.get(TikaCoreProperties.RESOURCE_NAME_KEY);
        if (StringUtils.isBlank(resourceName)) resourceName = "图片" + index;
        resourceName = resourceName.replaceAll("[\\r\\n\\t]+", " ");
        if (resourceName.length() > 120) resourceName = resourceName.substring(0, 120);
        Integer pageNumber = metadata.getInt(TikaPagedText.PAGE_NUMBER);
        if (pageNumber != null) return "第" + pageNumber + "页图片（" + resourceName + "）";
        return "文档图片（" + resourceName + "）";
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
            File normalized = normalizeImage(item.file, embeddedImages);
            if (normalized == null) {
                embeddedImages.failures.add(item.label + "未识别，图片格式不受支持或压缩失败");
                complete = false;
                continue;
            }
            item.file = normalized;

            if (!batch.isEmpty() && (batch.size() >= VISION_BATCH_SIZE
                    || batchBytes + normalized.length() > MAX_BATCH_IMAGE_BYTES)) {
                if (describeImageBatch(batch, section)) successCount += batch.size();
                else complete = false;
                batch.clear();
                batchBytes = 0;
            }
            batch.add(item);
            batchBytes += normalized.length();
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
            for (EmbeddedImage item : batch) {
                section.append(NN).append("图片").append(item.index).append("（").append(item.label).append("）");
            }
            section.append(NN).append(description.trim());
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

    private File normalizeImage(File imageFile, EmbeddedImages embeddedImages) {
        File tempFile = null;
        try {
            String mimeType = Config.TIKA.detect(imageFile);
            BufferedImage image;
            int width;
            int height;
            try (ImageInputStream input = ImageIO.createImageInputStream(imageFile)) {
                if (input == null) return null;
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) return null;
                ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    width = reader.getWidth(0);
                    height = reader.getHeight(0);
                    if ((long) width * height > MAX_IMAGE_PIXELS) return null;
                    boolean direct = imageFile.length() <= MAX_IMAGE_BYTES
                            && width <= MAX_IMAGE_EDGE && height <= MAX_IMAGE_EDGE
                            && ("image/png".equals(mimeType) || "image/jpeg".equals(mimeType));
                    if (direct) return imageFile;
                    image = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            if (image == null) return null;

            double scale = Math.min(1d, (double) MAX_IMAGE_EDGE / Math.max(width, height));
            int targetWidth = Math.max(1, (int) Math.round(width * scale));
            int targetHeight = Math.max(1, (int) Math.round(height * scale));
            boolean alpha = image.getColorModel().hasAlpha();
            BufferedImage normalized = new BufferedImage(targetWidth, targetHeight,
                    alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = normalized.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                if (!alpha) {
                    graphics.setColor(Color.WHITE);
                    graphics.fillRect(0, 0, targetWidth, targetHeight);
                }
                graphics.drawImage(image, 0, 0, targetWidth, targetHeight, null);
            } finally {
                graphics.dispose();
            }

            tempFile = fileSupport.createTempFile("kb-img-" + CommonsUtils.randomHex()
                    + (alpha ? ".png" : ".jpg"));
            if (!ImageIO.write(normalized, alpha ? "png" : "jpg", tempFile)
                    || tempFile.length() > MAX_IMAGE_BYTES) {
                FileUtils.deleteQuietly(tempFile);
                return null;
            }
            embeddedImages.tempFiles.add(tempFile);
            return tempFile;
        } catch (Exception e) {
            FileUtils.deleteQuietly(tempFile);
            log.warn("Failed to normalize embedded image : {}", imageFile.getName(), e);
            return null;
        }
    }

    /**
     * 合并正文与图片内容，并为图片区预留额度，避免长正文把图片全部截掉。
     */
    static String mergeContentAndImages(String body, String imageContent) {
        if (StringUtils.isBlank(imageContent)) return StringUtils.defaultString(body).trim();
        if (StringUtils.isBlank(body)) return imageContent.trim();

        int maxLength = VectorData.MAX_VECTOR_LENGTH;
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
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                BufferedImage image = renderer.renderImageWithDPI(i, 150, ImageType.RGB);
                File tempFile = fileSupport.createTempFile(CommonsUtils.randomHex() + ".png");
                ImageIO.write(image, "png", tempFile);
                images.add(tempFile);
            }

        } catch (IOException e) {
            log.warn("Failed to render PDF to images : {}", pdfFile.getName(), e);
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

        EmbeddedImage(File file, String label, int index) {
            this.file = file;
            this.label = label;
            this.index = index;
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
