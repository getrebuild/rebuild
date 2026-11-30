/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.rebuild.core.Application;
import com.rebuild.core.aibot2.AiBotException;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.OkHttpUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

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

    public FileData(String filepath) {
        this(filepath, new AibotFileSupport());
    }

    public FileData(File file) {
        this(file, new AibotFileSupport());
    }

    private FileData(Object fileOrPath, AibotFileSupport fileSupport) {
        this.fileOrPath = fileOrPath;
        this.fileSupport = fileSupport;
        this.documentParser = new DocumentContentParser(fileSupport);
        this.audioTranscriber = new AudioTranscriber(fileSupport);
    }

    @Override
    public String toVector() {
        final String filePath = fileOrPath.toString();
        final String fileKey = CACHE_KEY_PREFIX + filePath;
        String cached = Application.getCommonsCache().get(fileKey);
        if (cached != null) return cached;

        File file = null;
        if (fileOrPath instanceof File) {
            file = (File) fileOrPath;

        } else if (fileOrPath instanceof Path) {
            file = ((Path) fileOrPath).toFile();

        } else if (CommonsUtils.isExternalUrl(filePath)) {
            CommonsUtils.checkUrlSafe(filePath);
            try {
                file = OkHttpUtils.readBinary(filePath);
            } catch (IOException e) {
                log.error("Reading file error : {}", filePath, e);
            }

        } else {
            // 任意路径读取防护：文件键须为相对键（如 rb/..），不接受绝对路径；未命中存储目录即视为不存在
            if (filePath.contains(":") || filePath.startsWith("/") || filePath.startsWith("\\")) {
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

        String content;
        boolean cacheable = true;
        try {
            String mimeType = Config.TIKA.detect(file);

            if (mimeType != null && mimeType.startsWith("image/") && fileSupport.visionAvailable()) {
                content = fileSupport.describeImage(file);
            } else if (AudioTranscriber.isAudioFile(file, mimeType) && audioTranscriber.available()) {
                content = audioTranscriber.transcribe(file, filePath);
            } else {
                DocumentContentParser.ParsedContent parsed = documentParser.parse(file, mimeType);
                content = parsed.text;
                cacheable = parsed.complete;
            }
            content = StringUtils.trim(content);

            if (StringUtils.isBlank(content)) content = "无法识别文件";
            else content = VectorData.truncate(content);

        } catch (Throwable e) {
            throw new AiBotException("无法识别文件:" + CommonsUtils.getRootMessage(e));
        }

        String name = QiniuCloud.parseFileName(filePath);
        String res = String.format("文件（%s，fileKey=%s）内容如下：", name, filePath)
                + NN + content + NN +
                String.format("文件（%s，fileKey=%s）内容结束", name, filePath);
        if (cacheable) Application.getCommonsCache().put(fileKey, res);
        return res;
    }
}
