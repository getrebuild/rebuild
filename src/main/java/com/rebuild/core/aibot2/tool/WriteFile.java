/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.commons.CodecUtils;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 写文件（纯文本），生成临时文件并返回下载链接
 *
 * @author devezhao
 * @since 2026/12/11
 */
@Slf4j
public class WriteFile implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    // 单文件大小限制：2MB
    private static final long MAX_FILE_SIZE = 2 * 1024 * 1024;

    // 下载链接有效期：2 天
    private static final int DOWNLOAD_TOKEN_EXPIRES = 2 * 24 * 60 * 60;

    private static final String DOWNLOAD_HINT = "（链接 2 天内有效）";

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        final String fileName = args.getString("fileName");
        if (StringUtils.isBlank(fileName)) {
            throw new KnownToolException("文件名 (fileName) 不能为空");
        }

        String content = args.getString("content");
        if (content == null || content.isEmpty()) {
            throw new KnownToolException("文件内容 (content) 不能为空");
        }

        final String safeName = safeFileName(fileName);
        if ("csv".equalsIgnoreCase(FilenameUtils.getExtension(safeName)) && !content.startsWith("\uFEFF")) {
            // CSV 添加 BOM，保证 Excel 正确识别 UTF-8 中文
            content = "\uFEFF" + content;
        }

        final byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_SIZE) {
            throw new KnownToolException(String.format("文件内容不能超过 2MB，当前为 %.1fMB",
                    bytes.length / 1024.0 / 1024.0));
        }

        // 随机前缀避免覆盖与猜测
        final String tempName = "aibot-" + CommonsUtils.randomHex(true) + "-" + safeName;
        final File file = RebuildConfiguration.getFileOfTemp(tempName);
        try {
            FileUtils.writeByteArrayToFile(file, bytes);
        } catch (IOException ex) {
            throw new ToolException("文件写入失败 : " + ex.getMessage(), ex);
        }

        String fileUrl = String.format("/filex/download/%s?temp=yes&_csrfToken=%s&attname=%s",
                CodecUtils.urlEncode(file.getName()),
                AuthTokenManager.generateCsrfToken(DOWNLOAD_TOKEN_EXPIRES),
                CodecUtils.urlEncode(safeName));
        fileUrl = AppUtils.getContextPath(fileUrl);

        log.info("File generated via AI : {} ({} bytes)", tempName, bytes.length);

        String message = String.format("文件 [%s] 已生成，[点击下载](%s)，请将此下载链接展示给用户%s",
                safeName, fileUrl, DOWNLOAD_HINT);

        return JSONUtils.toJSONObject(
                new String[]{"status", "fileName", "fileSize", "downloadUrl", "message"},
                new Object[]{"ok", safeName, bytes.length, fileUrl, message});
    }

    /**
     * 文件名安全化。不限制扩展名（任意纯文本格式均可）
     *
     * @param fileName
     * @return
     */
    private static String safeFileName(String fileName) {
        String name = FilenameUtils.getName(StringUtils.defaultString(fileName)).trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "-");
        while (name.startsWith(".")) name = name.substring(1);
        name = name.replaceAll("[.\\s]+$", "").trim();

        if (StringUtils.isBlank(name)) {
            name = "AI-" + System.currentTimeMillis() + ".txt";
        }
        if (StringUtils.isBlank(FilenameUtils.getExtension(name))) {
            name += ".txt";
        }
        if (name.length() > 100) {
            String ext = "." + FilenameUtils.getExtension(name);
            int maxBase = Math.max(1, 100 - ext.length());
            name = StringUtils.left(FilenameUtils.getBaseName(name), maxBase) + ext;
        }
        return name;
    }
}
