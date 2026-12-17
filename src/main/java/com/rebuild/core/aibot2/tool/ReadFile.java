/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.vector.FileData;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 读取文件内容
 *
 * @author RB
 * @since 2026/12/17
 */
public class ReadFile implements Tool {

    private static final int MAX_FILES = 10;

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        List<String> fileKeys = new ArrayList<>();
        Object fileKeyArg = args.get("fileKey");
        if (fileKeyArg instanceof JSONArray) {
            for (Object o : (JSONArray) fileKeyArg) {
                if (o != null) fileKeys.add(o.toString().trim());
            }
        } else if (fileKeyArg != null) {
            fileKeys.add(fileKeyArg.toString().trim());
        }
        fileKeys.removeIf(StringUtils::isBlank);

        if (fileKeys.isEmpty()) {
            throw new KnownToolException("fileKey 不能为空");
        }
        if (fileKeys.size() > MAX_FILES) {
            throw new KnownToolException("一次最多读取 " + MAX_FILES + " 个文件");
        }

        AibotAgent agent = AibotContextHolder.getAgent();
        boolean visionNative = agent != null && agent.visionNative();

        JSONArray files = new JSONArray();
        JSONArray images = new JSONArray();
        for (String fileKey : fileKeys) {
            if (!isSafeFileKey(fileKey)) {
                throw new KnownToolException("不支持的文件标识（仅支持 rb/ 开头的系统文件）: " + fileKey);
            }

            String fileName = QiniuCloud.parseFileName(fileKey);
            JSONObject one = new JSONObject(true);
            one.put("fileKey", fileKey);
            one.put("fileName", fileName);

            FileData fileData = new FileData(fileKey);
            if (visionNative && isReadableImage(fileData)) {
                one.put("image", true);
                one.put("message", "图片已附后，请直接查看图片内容");

                JSONObject image = new JSONObject(true);
                image.put("key", fileKey);
                image.put("fileKey", fileKey);
                image.put("name", fileName);
                images.add(image);
            } else {
                try {
                    one.put("content", fileData.toVector());
                } catch (Exception ex) {
                    one.put("error", CommonsUtils.getRootMessage(ex));
                }
            }
            files.add(one);
        }

        JSONObject data = JSONUtils.toJSONObject(
                new String[]{"status", "files"},
                new Object[]{"ok", files});
        if (!images.isEmpty()) data.put("images", images);
        return data;
    }

    private static boolean isReadableImage(FileData fileData) {
        try {
            String mimeType = Config.TIKA.detect(fileData.resolveFile());
            return mimeType != null && mimeType.startsWith("image/") && fileData.toImagePart() != null;
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean isSafeFileKey(String fileKey) {
        if (CommonsUtils.isExternalUrl(fileKey)) return true;
        return fileKey.startsWith("rb/") && !fileKey.contains("..") && !fileKey.contains("\\");
    }
}
