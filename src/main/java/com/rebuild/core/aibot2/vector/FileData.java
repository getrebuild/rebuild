/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.openai.models.chat.completions.ChatCompletionContentPart;
import com.openai.models.chat.completions.ChatCompletionContentPartImage;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.AiBotException;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.ModelErrors;
import com.rebuild.core.aibot2.tool.ToolHelper;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.OkHttpUtils;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 文件
 *
 * @author Zixin
 * @since 2026/9/10
 */
@Slf4j
public class FileData implements VectorData {

    /**
     * AI 文件处理大小限制：50MB
     */
    private static final long MAX_FILE_SIZE = 50 * 1024 * 1024;

    private static final String CACHE_KEY_PREFIX = "FileData:v2:";

    private final Object fileOrPath;
    private final AibotFileSupport fileSupport;
    private final DocumentContentParser documentParser;
    private final AudioTranscriber audioTranscriber;
    private final File imagesDir;

    private File resolvedFile;

    public FileData(String filepath) {
        this(filepath, null);
    }

    public FileData(File file) {
        this(file, null);
    }

    public FileData(String filepath, File imagesDir) {
        this(filepath, new AibotFileSupport(), imagesDir);
    }

    public FileData(File file, File imagesDir) {
        this(file, new AibotFileSupport(), imagesDir);
    }

    private FileData(Object fileOrPath, AibotFileSupport fileSupport, File imagesDir) {
        this.fileOrPath = fileOrPath;
        this.fileSupport = fileSupport;
        this.imagesDir = imagesDir;
        this.documentParser = new DocumentContentParser(fileSupport, imagesDir);
        this.audioTranscriber = new AudioTranscriber(fileSupport);
    }

    @Override
    public String toVector() {
        final String filePath = fileOrPath.toString();
        final String fileKey = CACHE_KEY_PREFIX + filePath;
        // 知识库重建需要重新落图，不能复用仅含文本的旧缓存
        String cached = imagesDir == null ? Application.getCommonsCache().get(fileKey) : null;
        if (cached != null) return cached;

        File file = resolveFile();

        String content;
        boolean cacheable = true;
        try {
            String mimeType = Config.TIKA.detect(file);

            if (mimeType != null && mimeType.startsWith("image/")) {
                String imageDescription;
                if (fileSupport.visionAvailable()) {
                    content = fileSupport.describeImage(file);
                    imageDescription = StringUtils.trimToEmpty(content);
                } else {
                    content = imagesDir == null ? null : "图片文件（未配置视觉模型，未生成图片描述）";
                    imageDescription = "";
                }
                String persistedName = persistStandaloneImage(file, mimeType);
                if (StringUtils.isNotBlank(persistedName)) {
                    JSONObject entry = new JSONObject();
                    entry.put("file", persistedName);
                    entry.put("description", imageDescription);
                    JSONArray entries = new JSONArray();
                    entries.add(entry);
                    AibotFileSupport.writeImagesManifest(imagesDir, entries);
                }
            } else if (AudioTranscriber.isAudioFile(file, mimeType) && audioTranscriber.available()) {
                content = audioTranscriber.transcribe(file, filePath);
            } else {
                DocumentContentParser.ParsedContent parsed = documentParser.parse(file, mimeType);
                content = parsed.text;
                cacheable = parsed.complete;
            }
            content = StringUtils.trim(content);

            if (StringUtils.isBlank(content)) content = "无法识别文件";
            // 知识库构建由 KnowledgeBuilder 按资料上限截断，聊天推送仍限制在上下文范围内
            else if (imagesDir == null) content = VectorData.truncate(content);

        } catch (Throwable e) {
            throw new AiBotException("无法识别文件:" + ModelErrors.userMessage(e));
        }

        String name = QiniuCloud.parseFileName(filePath);
        String res = String.format("文件（%s，fileKey=%s）内容如下：", name, filePath)
                + NN + content + NN +
                String.format("文件（%s，fileKey=%s）内容结束", name, filePath);
        if (cacheable && imagesDir == null) Application.getCommonsCache().put(fileKey, res);
        return res;
    }

    /**
     * 文件键白名单：外部 URL，或 rb/ 开头的系统内文件键（不含路径穿越）
     *
     * @param fileKey
     * @return
     */
    public static boolean isSafeFileKey(String fileKey) {
        if (StringUtils.isBlank(fileKey)) return false;
        if (CommonsUtils.isExternalUrl(fileKey)) return true;
        return fileKey.startsWith("rb/") && !fileKey.contains("..") && !fileKey.contains("\\");
    }

    /**
     * 定位并校验文件（实例内缓存结果）
     *
     * @return
     */
    public File resolveFile() {
        if (resolvedFile != null) return resolvedFile;

        resolvedFile = resolveFile0(fileOrPath);
        return resolvedFile;
    }

    /**
     * 定位并校验文件键
     *
     * @param fileKey
     * @return
     */
    public static File resolveFile(String fileKey) {
        return resolveFile0(fileKey);
    }

    private static File resolveFile0(Object fileOrPath) {
        final String filePath = fileOrPath.toString();
        File file = null;
        if (fileOrPath instanceof File) {
            file = (File) fileOrPath;

        } else if (fileOrPath instanceof Path) {
            file = ((Path) fileOrPath).toFile();

        } else if (CommonsUtils.isExternalUrl(filePath)) {
            HttpUrl targetUrl = ToolHelper.checkUrlSafe(filePath);
            try {
                file = OkHttpUtils.readBinary(ToolHelper.newSafeHttpClient(0, true), targetUrl);
            } catch (IOException e) {
                log.error("Reading file error : {}", filePath, e);
            }

        } else {
            // 任意路径读取防护：文件键须为 rb/ 开头的相对键或 http(s) URL；未命中存储目录即视为不存在
            if (!isSafeFileKey(filePath)) {
                throw new AiBotException("无法读取文件:" + filePath);
            }

            file = RebuildConfiguration.getFileOfTemp(filePath);
            if (!file.exists()) file = RebuildConfiguration.getFileOfData(filePath);
            if (!file.exists() && QiniuCloud.instance().available()) {
                try {
                    file = QiniuCloud.downloadFile(filePath);
                } catch (Exception e) {
                    log.warn("Cannot download file from cloud : {}", filePath);
                }
            }
        }

        if (file == null || !file.isFile()) {
            throw new AiBotException("无法读取文件:" + filePath);
        }

        if (FileUtils.sizeOf(file) > MAX_FILE_SIZE) {
            throw new AiBotException("文件大小超过限制（50MB）");
        }

        return file;
    }

    /**
     * 转为多模态图片内容块，非图片或无法处理时返回 null
     *
     * @return
     */
    public ChatCompletionContentPart toImagePart() {
        try {
            File file = resolveFile();
            String mimeType = Config.TIKA.detect(file);
            if (mimeType == null || !mimeType.startsWith("image/")) return null;

            List<File> tempFiles = new ArrayList<>();
            try {
                File normalized = fileSupport.normalizeImage(file, tempFiles);
                if (normalized == null) {
                    log.warn("Skip direct image (cannot normalize) : {}", file.getName());
                    return null;
                }
                String normalizedMime = StringUtils.defaultIfBlank(Config.TIKA.detect(normalized), mimeType);
                String base64 = CommonsUtils.fileToBase64(normalized);
                return ChatCompletionContentPart.ofImageUrl(
                        ChatCompletionContentPartImage.builder()
                                .imageUrl(ChatCompletionContentPartImage.ImageUrl.builder()
                                        .url(String.format("data:%s;base64,%s", normalizedMime, base64))
                                        .build())
                                .build());
            } finally {
                tempFiles.forEach(FileUtils::deleteQuietly);
            }
        } catch (Exception e) {
            log.warn("Skip direct image : {}", fileOrPath, e);
            return null;
        }
    }

    private String persistStandaloneImage(File file, String mimeType) {
        if (imagesDir == null) return null;
        try {
            String extension = imageExtension(mimeType);
            if (extension == null) {
                extension = FilenameUtils.getExtension(file.getName()).toLowerCase();
            }
            if (!extension.matches("png|jpg|jpeg|gif|bmp|webp|tiff?")) {
                log.warn("Skip unsupported image format : {} ({})", file.getName(), mimeType);
                return null;
            }

            FileUtils.forceMkdir(imagesDir);
            String name = AibotFileSupport.safeImageName(file.getName());
            String filename = "1" + (StringUtils.isBlank(name) ? "" : "_" + name);
            String persistedName = filename + "." + extension;
            FileUtils.copyFile(file, new File(imagesDir, persistedName));
            return persistedName;
        } catch (Exception e) {
            log.warn("Failed to persist image : {}", file.getName(), e);
            return null;
        }
    }

    private static String imageExtension(String mimeType) {
        if (mimeType == null) return null;
        switch (mimeType) {
            case "image/png": return "png";
            case "image/jpeg": return "jpg";
            case "image/gif": return "gif";
            case "image/bmp": return "bmp";
            case "image/webp": return "webp";
            case "image/tiff": return "tiff";
            default: return null;
        }
    }
}
