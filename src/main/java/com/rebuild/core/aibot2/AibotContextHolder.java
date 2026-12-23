/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import org.springframework.core.NamedThreadLocal;

import java.util.Set;
import java.util.function.Consumer;

/**
 * @author devezhao
 * @since 2026/9/22
 * @see com.rebuild.core.service.general.RevisionHistoryObserver
 * @see com.rebuild.core.service.trigger.RobotTriggerObserver
 */
public class AibotContextHolder {

    private static final ThreadLocal<ID> AI_SOURCE = new NamedThreadLocal<>("AI source");

    private static final ThreadLocal<AibotAgent> AGENT = new NamedThreadLocal<>("AI agent");

    private static final ThreadLocal<Boolean> ANONYMOUS = new NamedThreadLocal<>("AI anonymous");

    private static final ThreadLocal<Boolean> NON_INTERACTIVE = new NamedThreadLocal<>("AI non-interactive");

    private static final ThreadLocal<Boolean> INTERNAL_ASK = new NamedThreadLocal<>("AI internal ask");

    // 智能体协作深度，子智能体执行时为 1，避免递归协作
    private static final ThreadLocal<Integer> DELEGATE_DEPTH = new NamedThreadLocal<>("AI delegate depth");

    // 工具执行进度推送通道（仅父线程持有，用于协作期间保持 SSE 连接）
    private static final ThreadLocal<Consumer<String>> TOOL_ECHO = new NamedThreadLocal<>("AI tool echo");

    // 工具执行产生的记录收集器（用于触发器日志展示业务结果）
    private static final ThreadLocal<Set<ID>> TOOL_AFFECTED = new NamedThreadLocal<>("AI tool affected");

    /**
     * @param chatid
     * @return
     */
    public static ID setSource(ID chatid) {
        ID old = AI_SOURCE.get();
        AI_SOURCE.set(chatid);
        return old;
    }

    /**
     * @return
     */
    public static ID getSource() {
        return AI_SOURCE.get();
    }

    /**
     * @param restore 传 null 则清理，否则恢复为指定值
     */
    public static void clearSource(ID restore) {
        if (restore == null) AI_SOURCE.remove();
        else AI_SOURCE.set(restore);
    }

    /**
     * @param agent
     * @param anonymous
     */
    public static void setAgent(AibotAgent agent, boolean anonymous) {
        AGENT.set(agent);
        ANONYMOUS.set(anonymous);
    }

    /**
     * 替换当前 Agent，返回原值（用于嵌套调用恢复）
     *
     * @param agent
     * @return
     */
    public static AibotAgent swapAgent(AibotAgent agent) {
        AibotAgent old = AGENT.get();
        restoreAgent(agent);
        return old;
    }

    /**
     * @param agent
     */
    public static void restoreAgent(AibotAgent agent) {
        if (agent == null) AGENT.remove();
        else AGENT.set(agent);
    }

    /**
     * @return
     */
    public static AibotAgent getAgent() {
        return AGENT.get();
    }

    /**
     * @return
     */
    public static boolean isAnonymous() {
        return Boolean.TRUE.equals(ANONYMOUS.get());
    }

    /**
     * 非交互执行标记。定时任务等无用户交互场景下，仅用于提示词引导，不影响二次确认
     *
     * @param nonInteractive
     * @return 原值
     */
    public static boolean setNonInteractive(boolean nonInteractive) {
        boolean old = Boolean.TRUE.equals(NON_INTERACTIVE.get());
        if (nonInteractive) NON_INTERACTIVE.set(true);
        else NON_INTERACTIVE.remove();
        return old;
    }

    /**
     * @return
     */
    public static boolean isNonInteractive() {
        return Boolean.TRUE.equals(NON_INTERACTIVE.get());
    }

    /**
     * 内部调用标记（如文件内容解析）。仅影响提示词构建：不注入用户上下文、记忆等
     *
     * @param internalAsk
     * @return 原值
     */
    public static boolean setInternalAsk(boolean internalAsk) {
        boolean old = Boolean.TRUE.equals(INTERNAL_ASK.get());
        if (internalAsk) INTERNAL_ASK.set(true);
        else INTERNAL_ASK.remove();
        return old;
    }

    /**
     * @return
     */
    public static boolean isInternalAsk() {
        return Boolean.TRUE.equals(INTERNAL_ASK.get());
    }

    /**
     * @return 当前协作深度，0 表示主智能体
     */
    public static int getDelegateDepth() {
        Integer depth = DELEGATE_DEPTH.get();
        return depth == null ? 0 : depth;
    }

    /**
     * @param depth
     * @return 原值
     */
    public static int setDelegateDepth(int depth) {
        int old = getDelegateDepth();
        if (depth <= 0) DELEGATE_DEPTH.remove();
        else DELEGATE_DEPTH.set(depth);
        return old;
    }

    /**
     * @param echo
     * @return 原值
     */
    public static Consumer<String> swapToolEcho(Consumer<String> echo) {
        Consumer<String> old = TOOL_ECHO.get();
        restoreToolEcho(echo);
        return old;
    }

    /**
     * @param echo 传 null 则清理
     */
    public static void restoreToolEcho(Consumer<String> echo) {
        if (echo == null) TOOL_ECHO.remove();
        else TOOL_ECHO.set(echo);
    }

    /**
     * @return
     */
    public static Consumer<String> getToolEcho() {
        return TOOL_ECHO.get();
    }

    public static void addToolAffected(ID recordId) {
        Set<ID> affected = TOOL_AFFECTED.get();
        if (affected != null && recordId != null) affected.add(recordId);
    }

    /**
     * @param affected
     * @return 原收集器
     */
    public static Set<ID> swapToolAffected(Set<ID> affected) {
        Set<ID> old = TOOL_AFFECTED.get();
        if (affected == null) TOOL_AFFECTED.remove();
        else TOOL_AFFECTED.set(affected);
        return old;
    }

    public static void clear() {
        AI_SOURCE.remove();
        AGENT.remove();
        ANONYMOUS.remove();
        NON_INTERACTIVE.remove();
        INTERNAL_ASK.remove();
        DELEGATE_DEPTH.remove();
        TOOL_ECHO.remove();
        TOOL_AFFECTED.remove();
    }
}
