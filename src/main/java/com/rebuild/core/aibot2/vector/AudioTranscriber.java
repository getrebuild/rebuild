/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.fasterxml.jackson.core.type.TypeReference;
import com.openai.client.OpenAIClient;
import com.openai.core.JsonValue;
import com.openai.models.audio.transcriptions.TranscriptionCreateParams;
import com.openai.models.audio.transcriptions.TranscriptionCreateResponse;
import com.rebuild.core.aibot2.AiBotException;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.ModelErrors;
import com.rebuild.utils.CommonsUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 音频文件转写。
 *
 * @author Zixin
 * @since 2026/11/29
 */
@Slf4j
class AudioTranscriber {

    /**
     * 语音识别大小限制：25MB（transcription 接口限制）
     */
    private static final long MAX_AUDIO_SIZE = 25 * 1024 * 1024;

    /**
     * 支持语音识别的音频扩展名
     */
    private static final Set<String> AUDIO_EXTS = new HashSet<>(Arrays.asList(
            "mp3", "m4a", "wav", "amr", "aac", "flac", "ogg", "opus", "wma", "webm"));

    private final AibotFileSupport fileSupport;

    AudioTranscriber(AibotFileSupport fileSupport) {
        this.fileSupport = fileSupport;
    }

    /**
     * 当前是否启用了语音识别。
     *
     * @return
     */
    boolean available() {
        return StringUtils.isNotBlank(asrModel());
    }

    /**
     * 是否为音频文件（MIME 或扩展名判断）
     *
     * @param file
     * @param mimeType
     * @return
     */
    static boolean isAudioFile(File file, String mimeType) {
        if (mimeType != null && mimeType.startsWith("audio/")) return true;
        return AUDIO_EXTS.contains(FilenameUtils.getExtension(file.getName()).toLowerCase());
    }

    /**
     * 当前生效的语音识别模型（agent 优先回退系统配置，均未配置返回 null 即不启用）
     *
     * @return
     */
    private static String asrModel() {
        AibotAgent agent = AibotContextHolder.getAgent();
        return agent != null ? agent.asrModel() : Config.getAsrModel();
    }

    /**
     * 通过语音识别转写音频内容（agent 自有 API 连接时使用 agent 的网关）
     *
     * @param file
     * @param sourcePath
     * @return
     */
    String transcribe(File file, String sourcePath) {
        if (FileUtils.sizeOf(file) > MAX_AUDIO_SIZE) {
            throw new AiBotException("音频文件超过 25MB，无法转写");
        }

        AibotAgent agent = AibotContextHolder.getAgent();
        OpenAIClient client = agent != null ? agent.client() : Config.getClient();

        // 接口按文件名扩展名识别格式，下载的临时文件可能无扩展名，需用源路径的扩展名补名
        File asrFile = file;
        try {
            if (!AUDIO_EXTS.contains(FilenameUtils.getExtension(asrFile.getName()).toLowerCase())) {
                String sourceExt = FilenameUtils.getExtension(sourcePath).toLowerCase();
                if (AUDIO_EXTS.contains(sourceExt)) {
                    asrFile = fileSupport.createTempFile("asr-" + CommonsUtils.randomHex() + "." + sourceExt);
                    FileUtils.copyFile(file, asrFile);
                }
            }

            TranscriptionCreateResponse resp = client.audio().transcriptions().create(
                    TranscriptionCreateParams.builder()
                            .file(asrFile.toPath())
                            .model(asrModel())
                            .build());

            if (resp.isTranscription()) {
                return StringUtils.trim(resp.asTranscription().text());
            }
            // 兼容非标准网关的响应结构
            JsonValue json = resp._json().orElse(null);
            if (json != null) {
                Map<String, Object> values = json.convert(new TypeReference<Map<String, Object>>() {});
                if (values != null && values.get("text") != null) {
                    return StringUtils.trim(String.valueOf(values.get("text")));
                }
            }
            throw new AiBotException("语音识别返回内容为空");

        } catch (IOException e) {
            log.warn("Audio transcribe failed : {}", file, e);
            throw new AiBotException("语音识别失败:" + ModelErrors.userMessage(e));
        } finally {
            if (asrFile != file) FileUtils.deleteQuietly(asrFile);
        }
    }
}
