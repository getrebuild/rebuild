/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.alibaba.fastjson.JSONArray;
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
import java.nio.charset.StandardCharsets;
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

    // 过小、空白/渐变的装饰图没有信息量，不落盘也不送视觉模型
    private static final int MIN_USEFUL_IMAGE_EDGE = 48;
    // 区域均值缩略图边长，用于检测细线条细节
    private static final int DETAIL_GRID_EDGE = 256;
    private static final int DETAIL_MIN_DIFF = 10;
    private static final double DETAIL_MIN_RATIO = 0.002d;
    // 判重指纹：64×64 区域均值图，仅同尺寸且均值与最大块差都很小时才视为重复
    private static final int FINGERPRINT_SIZE = 64;
    private static final double DUPLICATE_MEAN_DIFF = 1.5d;
    private static final int DUPLICATE_MAX_DIFF = 12;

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
     * 是否为有信息量的图片：尺寸不过小，且存在足够的局部明暗差异（排除空白、纯色与平滑渐变）。
     *
     * @param imageFile
     * @return
     */
    static boolean isUsefulImage(File imageFile) {
        ImageInfo info = analyzeImage(imageFile);
        return info != null && info.useful;
    }

    /**
     * 一次解码同时计算有用性（区域均值网格 + 局部梯度）与判重指纹。
     *
     * @param imageFile
     * @return
     */
    static ImageInfo analyzeImage(File imageFile) {
        if (imageFile == null || !imageFile.isFile()) return null;
        try {
            BufferedImage image = ImageIO.read(imageFile);
            if (image == null) return null;
            int width = image.getWidth();
            int height = image.getHeight();
            if (width <= 0 || height <= 0) return null;

            int cellWidth = Math.max(1, (width + DETAIL_GRID_EDGE - 1) / DETAIL_GRID_EDGE);
            int cellHeight = Math.max(1, (height + DETAIL_GRID_EDGE - 1) / DETAIL_GRID_EDGE);
            int cols = (width + cellWidth - 1) / cellWidth;
            int rows = (height + cellHeight - 1) / cellHeight;
            int cells = cols * rows;

            int[] sumR = new int[cells];
            int[] sumG = new int[cells];
            int[] sumB = new int[cells];
            int[] counts = new int[cells];
            int[] xCell = new int[width];
            for (int x = 0; x < width; x++) xCell[x] = x / cellWidth;

            int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
            for (int y = 0; y < height; y++) {
                int rowBase = (y / cellHeight) * cols;
                int pixelBase = y * width;
                for (int x = 0; x < width; x++) {
                    int rgb = pixels[pixelBase + x];
                    int idx = rowBase + xCell[x];
                    sumR[idx] += (rgb >> 16) & 0xFF;
                    sumG[idx] += (rgb >> 8) & 0xFF;
                    sumB[idx] += rgb & 0xFF;
                    counts[idx]++;
                }
            }

            int[] gridR = new int[cells];
            int[] gridG = new int[cells];
            int[] gridB = new int[cells];
            int[] gray = new int[cells];
            for (int i = 0; i < cells; i++) {
                int count = Math.max(1, counts[i]);
                int r = sumR[i] / count;
                int g = sumG[i] / count;
                int b = sumB[i] / count;
                gridR[i] = r;
                gridG[i] = g;
                gridB[i] = b;
                gray[i] = (r * 30 + g * 59 + b * 11) / 100;
            }

            boolean useful = width >= MIN_USEFUL_IMAGE_EDGE && height >= MIN_USEFUL_IMAGE_EDGE
                    && hasEnoughDetail(gray, cols, rows);
            int[] fingerprint = buildFingerprint(gridR, gridG, gridB, cols, rows);
            return new ImageInfo(width, height, useful, fingerprint);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasEnoughDetail(int[] gray, int cols, int rows) {
        // 排除边缘噪声与装饰边框，只看画面内部的实际细节
        int margin = Math.max(2, Math.min(cols, rows) / 20);
        int innerCols = cols - margin * 2;
        int innerRows = rows - margin * 2;
        if (innerCols < 8 || innerRows < 8) return false;

        int maxCol = cols - margin - 1;
        int maxRow = rows - margin - 1;
        int diffCount = 0;
        int total = 0;
        for (int r = margin; r <= maxRow; r++) {
            int base = r * cols;
            for (int c = margin; c <= maxCol; c++) {
                int value = gray[base + c];
                if (c < maxCol) {
                    total++;
                    if (Math.abs(value - gray[base + c + 1]) >= DETAIL_MIN_DIFF) diffCount++;
                }
                if (r < maxRow) {
                    total++;
                    if (Math.abs(value - gray[base + cols + c]) >= DETAIL_MIN_DIFF) diffCount++;
                }
            }
        }
        return total > 0 && diffCount >= 4 && (double) diffCount / total >= DETAIL_MIN_RATIO;
    }

    private static int[] buildFingerprint(int[] gridR, int[] gridG, int[] gridB, int cols, int rows) {
        int[] fingerprint = new int[FINGERPRINT_SIZE * FINGERPRINT_SIZE];
        for (int fy = 0; fy < FINGERPRINT_SIZE; fy++) {
            int y0 = fy * rows / FINGERPRINT_SIZE;
            int y1 = Math.min(rows, Math.max(y0 + 1, (fy + 1) * rows / FINGERPRINT_SIZE));
            for (int fx = 0; fx < FINGERPRINT_SIZE; fx++) {
                int x0 = fx * cols / FINGERPRINT_SIZE;
                int x1 = Math.min(cols, Math.max(x0 + 1, (fx + 1) * cols / FINGERPRINT_SIZE));
                int r = 0;
                int g = 0;
                int b = 0;
                int count = 0;
                for (int y = y0; y < y1; y++) {
                    int base = y * cols;
                    for (int x = x0; x < x1; x++) {
                        int idx = base + x;
                        r += gridR[idx];
                        g += gridG[idx];
                        b += gridB[idx];
                        count++;
                    }
                }
                count = Math.max(1, count);
                fingerprint[fy * FINGERPRINT_SIZE + fx] = ((r / count) << 16) | ((g / count) << 8) | (b / count);
            }
        }
        return fingerprint;
    }

    /**
     * 是否为同内容重复图：要求尺寸完全一致，且区域均值指纹的平均差与最大块差都很小，
     * 避免版式相同但文字/数值不同的截图被误判。
     *
     * @param a
     * @param b
     * @return
     */
    static boolean isDuplicate(ImageInfo a, ImageInfo b) {
        if (a == null || b == null || a.fingerprint == null || b.fingerprint == null) return false;
        if (a.width != b.width || a.height != b.height) return false;
        if (a.fingerprint.length == 0 || a.fingerprint.length != b.fingerprint.length) return false;

        int sum = 0;
        int max = 0;
        for (int i = 0; i < a.fingerprint.length; i++) {
            int pa = a.fingerprint[i];
            int pb = b.fingerprint[i];
            int diff = (Math.abs(((pa >> 16) & 0xFF) - ((pb >> 16) & 0xFF))
                    + Math.abs(((pa >> 8) & 0xFF) - ((pb >> 8) & 0xFF))
                    + Math.abs((pa & 0xFF) - (pb & 0xFF))) / 3;
            sum += diff;
            if (diff > max) max = diff;
        }
        return max <= DUPLICATE_MAX_DIFF && (double) sum / a.fingerprint.length <= DUPLICATE_MEAN_DIFF;
    }

    static class ImageInfo {
        final int width;
        final int height;
        final boolean useful;
        final int[] fingerprint;

        ImageInfo(int width, int height, boolean useful, int[] fingerprint) {
            this.width = width;
            this.height = height;
            this.useful = useful;
            this.fingerprint = fingerprint;
        }
    }

    static void writeImagesManifest(File imagesDir, JSONArray entries) {
        if (imagesDir == null || entries == null) return;
        try {
            FileUtils.forceMkdir(imagesDir);
            File manifest = new File(imagesDir, VectorData.IMAGES_MANIFEST);
            FileUtils.writeStringToFile(manifest, entries.toJSONString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Failed to write images manifest : {}", imagesDir, e);
        }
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
