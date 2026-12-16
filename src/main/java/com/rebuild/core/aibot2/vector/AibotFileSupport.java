/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.AskRequest;
import com.rebuild.core.aibot2.ChatManager;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.OkHttpUtils;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * AI 文件解析的视觉模型与临时文件支持。
 *
 * @author Zixin
 * @since 2026/11/29
 */
@Slf4j
class AibotFileSupport {

    static final String IMAGE_ASK =
            "请详细描述这张图片中的内容，包括所有可见的文字、数据、表格、界面元素等信息";

    /**
     * 图片落盘硬上限：允许超过视觉输入上限的图片先落盘再缩放，但防止异常文件无限写入临时目录
     */
    static final int MAX_IMAGE_INPUT_BYTES = 16 * 1024 * 1024;

    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_IMAGE_PIXELS = 40_000_000;
    private static final int MAX_IMAGE_EDGE = 2048;

    /**
     * 将图片原始名称处理为可安全拼接到文件名中的片段。
     *
     * @param name
     * @return
     */
    static String safeImageName(String name) {
        if (StringUtils.isBlank(name)) return "";

        name = name.replaceAll("(?i)\\.(png|jpe?g|gif|bmp|webp|tiff?|svg|emf|wmf)$", "");
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_");
        name = name.replaceAll("\\s+", "_");
        name = name.replaceAll("_+", "_").replaceAll("^_+|_+$", "");
        if (name.length() > 40) {
            name = name.substring(0, 40).replaceAll("_+$", "");
        }
        return name;
    }

    /**
     * 是否可进行图片视觉识别（需配置视觉模型，智能体优先）
     *
     * @return
     */
    boolean visionAvailable() {
        AibotAgent agent = AibotContextHolder.getAgent();
        if (agent != null) {
            return agent.available() && StringUtils.isNotBlank(agent.visionModel());
        }
        return Config.availableAiBot() && StringUtils.isNotBlank(Config.getVisionModel());
    }

    /**
     * 归一化图片为视觉输入格式（最大边 2048、上限 4MB，非 png/jpg 或超限时缩放转码）
     *
     * @param imageFile
     * @param tempFiles 生成的临时文件追加到此列表，由调用方清理
     * @return 原图或临时文件，失败返回 null
     */
    File normalizeImage(File imageFile, List<File> tempFiles) {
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

            tempFile = createTempFile("ai-img-" + CommonsUtils.randomHex()
                    + (alpha ? ".png" : ".jpg"));
            if (!ImageIO.write(normalized, alpha ? "png" : "jpg", tempFile)
                    || tempFile.length() > MAX_IMAGE_BYTES) {
                FileUtils.deleteQuietly(tempFile);
                return null;
            }
            if (tempFiles != null) tempFiles.add(tempFile);
            return tempFile;
        } catch (Exception e) {
            FileUtils.deleteQuietly(tempFile);
            log.warn("Failed to normalize image : {}", imageFile.getName(), e);
            return null;
        }
    }

    /**
     * 识别单张图片。
     *
     * @param file
     * @return
     */
    String describeImage(File file) {
        return describeImagesWithAI(Collections.singletonList(file), IMAGE_ASK);
    }

    /**
     * 内部图片识别请求。
     */
    String describeImagesWithAI(List<File> files, String askContent) {
        AibotAgent agent = AibotContextHolder.getAgent();

        // 内部解析调用：会话归属当前用户，但提示词不注入用户上下文与记忆
        boolean oldInternalAsk = AibotContextHolder.setInternalAsk(true);
        try {
            return ChatManager.ask(new AskRequest(askContent)
                    .setFiles(files)
                    .setAgent(agent)
                    .setSource(ChatManager.SOURCE_SYS + "FileData"))[0];
        } finally {
            AibotContextHolder.setInternalAsk(oldInternalAsk);
        }
    }

    /**
     * @param filename
     * @return
     */
    File createTempFile(String filename) {
        return RebuildConfiguration.getFileOfTemp(filename);
    }

    /**
     * 下载远程图片到指定文件。每个请求（含重定向）都做内网地址校验。
     *
     * @param url
     * @param target
     * @return
     * @throws IOException
     */
    File downloadImage(String url, File target) throws IOException {
        OkHttpClient client = OkHttpUtils.getHttpClient().newBuilder()
                .addNetworkInterceptor(chain -> {
                    CommonsUtils.checkUrlSafe(chain.request().url().toString());
                    return chain.proceed(chain.request());
                }).build();
        Request request = OkHttpUtils.useHeaders(new Request.Builder().url(url), null).build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Unexpected HTTP status : " + response.code());
            }

            ResponseBody body = response.body();
            if (body == null) throw new IOException("Empty response body");
            if (body.contentLength() > MAX_IMAGE_INPUT_BYTES) {
                throw new IOException("Remote image exceeds size limit");
            }

            try (InputStream input = body.byteStream();
                 OutputStream output = Files.newOutputStream(target.toPath())) {
                copyWithLimit(input, output);
            }
        }
        return target;
    }

    /**
     * 按硬上限复制图片流。
     *
     * @param input
     * @param output
     * @throws IOException
     */
    static void copyWithLimit(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > MAX_IMAGE_INPUT_BYTES) {
                throw new IOException("Image exceeds size limit");
            }
            output.write(buffer, 0, read);
        }
    }
}
