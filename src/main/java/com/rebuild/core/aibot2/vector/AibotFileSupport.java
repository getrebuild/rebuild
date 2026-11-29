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
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * AI 文件解析的视觉模型与临时文件支持。
 *
 * @author Zixin
 * @since 2026/11/29
 */
class AibotFileSupport {

    static final String IMAGE_ASK =
            "请详细描述这张图片中的内容，包括所有可见的文字、数据、表格、界面元素等信息";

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
}
