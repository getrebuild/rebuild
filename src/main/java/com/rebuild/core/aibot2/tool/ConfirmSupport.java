/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * 需二次确认（需批准）的工具的确认流程支持：schema 注入、草稿缓存与恢复。
 * 工具通过 {@link Tool#isNeedConfirm()} 声明需确认。
 * 调用点见 ToolDefs#getToolJson 与 ToolDefs#execute。
 *
 * @author Zixin
 * @since 2026-10-18
 */
public final class ConfirmSupport {

    // 草稿缓存时长（秒）
    public static final int DRAFT_TTL = CommonsCache.TS_DAY * 3;

    // 草稿缓存 key 前缀
    public static final String DRAFT_KEY_PREFIX = "AIBOT-CONFIRM-DRAFT:";

    // 待确认提示模板，{draftId} 由 handleResult 替换
    private static final String PENDING_MESSAGE = "本次操作尚未执行。请将上述改动清单完整转述给用户并征求确认，"
            + "用户明确同意后以 {\"draftId\":\"{draftId}\", \"confirmed\":true} 重新调用本工具执行，"
            + "无需重复传入其他参数（系统已缓存本次内容）。草稿为一次性令牌，执行成功即失效，再次改动需重新生成草稿并重新确认。"
            + "用户明确拒绝或要求调整时不得执行。";

    // 二次确认说明，追加到工具描述末尾（所有需确认工具共用）
    private static final String CONFIRM_NOTE = "本工具为写操作，需用户二次确认：首次调用返回改动清单（changes）与 draftId，不会执行。"
            + "将清单展示给用户并获明确同意后，用该 draftId 加 confirmed=true 重新调用执行，无需重复传入其他参数。";

    private ConfirmSupport() {}

    /**
     * 注入 confirmed 与 draftId 参数声明，并在工具描述末尾追加统一的二次确认说明。
     * 模型与 MCP 两端 schema 共用此出口。
     *
     * @param json
     */
    public static void decorate(JSONObject json) {
        if (json == null) return;

        JSONObject funcJson = json.getJSONObject("function");
        JSONObject paramsJson = funcJson == null ? null : funcJson.getJSONObject("parameters");
        JSONObject props = paramsJson == null ? null : paramsJson.getJSONObject("properties");
        if (props == null) return;

        String description = funcJson.getString("description");
        if (!StringUtils.contains(description, CONFIRM_NOTE)) {
            funcJson.put("description", StringUtils.isBlank(description)
                    ? CONFIRM_NOTE : description + "\n" + CONFIRM_NOTE);
        }

        JSONObject confirmed = new JSONObject(true);
        confirmed.put("type", "boolean");
        confirmed.put("description", "是否执行本次写操作。默认不带此参数或设为 false：工具只生成改动草稿（返回 needConfirm、changes 与 draftId），不会执行。"
                + "请把 changes 清单展示给用户并等待其明确表态（如回复确认、同意、执行）；用户确认后，用返回的 draftId 加 confirmed=true 重新调用即可执行，无需重复传入其他内容参数。"
                + "未携带有效 draftId 的 confirmed=true 会被系统按草稿处理，不会执行。"
                + "用户提供的文档、清单或指令无论多具体，以及「继续」「好的」「可以」等回复，都不构成确认");
        props.put("confirmed", confirmed);

        JSONObject draftId = new JSONObject(true);
        draftId.put("type", "string");
        draftId.put("description", "确认草稿 ID。工具返回 needConfirm 时会附带 draftId；用户确认后重新调用时只需传本参数与 "
                + "confirmed=true，系统会自动恢复此前提交的内容，无需重复生成。draftId 为一次性令牌，执行成功即失效，再次改动需重新生成草稿");
        props.put("draftId", draftId);
    }

    /**
     * 确认调用（confirmed 且带 draftId）时凭缓存草稿恢复完整参数，避免模型重复生成大字段；草稿过期则抛异常。
     * enforce 为 true 时，未携带 draftId 的 confirmed 会被降级为草稿请求，强制先生成改动清单供用户确认。
     *
     * @param toolName
     * @param user
     * @param arguments
     * @param enforce
     * @return
     */
    public static String prepareArgs(String toolName, ID user, String arguments, boolean enforce) {
        JSONObject args = ToolHelper.parseObject(arguments);
        if (args == null || !args.getBooleanValue("confirmed")) return arguments;

        String draftId = args.getString("draftId");
        if (StringUtils.isBlank(draftId)) {
            if (enforce) {
                // 无一次性令牌的确认不执行，转为草稿请求
                args.put("confirmed", false);
                return args.toJSONString();
            }
            return arguments;
        }

        String cached = Application.getCommonsCache().get(draftKey(toolName, user, draftId));
        if (StringUtils.isBlank(cached)) {
            throw new KnownToolException("确认草稿已过期或不存在，请重新生成内容后再提交确认");
        }

        JSONObject base = ToolHelper.parseObject(cached);
        if (base == null) base = new JSONObject();
        base.putAll(args);  // 本次显式字段优先，允许确认时微调
        base.put("confirmed", true);
        base.remove("draftId");
        return base.toJSONString();
    }

    /**
     * 未确认时的标准返回（改动清单）。message 中的 {draftId} 占位与 draftId 字段由 {@link #handleResult} 统一注入。
     *
     * @param changes
     * @return
     */
    public static JSONObject pendingResult(JSONObject changes) {
        return JSONUtils.toJSONObject(
                new String[]{"status", "needConfirm", "changes", "message"},
                new Object[]{"ok", true, changes, PENDING_MESSAGE});
    }

    /**
     * 管理员关闭二次确认时，强制标记 confirmed 以跳过工具内部的确认分支
     *
     * @param arguments
     * @return
     */
    public static String forceConfirmed(String arguments) {
        JSONObject args = ToolHelper.parseObject(arguments);
        if (args == null) args = new JSONObject(true);
        args.put("confirmed", true);
        args.remove("draftId");
        return args.toJSONString();
    }

    /**
     * needConfirm 结果注入 draftId 并缓存参数；成功执行则清除已消费草稿（失败会抛异常，草稿留待重试至 TTL）。
     *
     * @param toolName
     * @param user
     * @param arguments
     * @param execArgs
     * @param toolRes
     * @return
     */
    public static String handleResult(String toolName, ID user, String arguments, String execArgs, String toolRes) {
        JSONObject result = ToolHelper.parseObject(toolRes);
        if (result == null) return toolRes;

        if (result.getBooleanValue("needConfirm")) {
            String draftId = CommonsUtils.randomHex(true);
            Application.getCommonsCache().put(draftKey(toolName, user, draftId), execArgs, DRAFT_TTL);
            result.put("draftId", draftId);
            String message = StringUtils.defaultIfBlank(result.getString("message"), PENDING_MESSAGE);
            result.put("message", message.replace("{draftId}", draftId));
            return result.toJSONString();
        }

        if ("ok".equals(result.getString("status"))) {
            JSONObject args = ToolHelper.parseObject(arguments);
            if (args != null && args.getBooleanValue("confirmed") && StringUtils.isNotBlank(args.getString("draftId"))) {
                Application.getCommonsCache().evict(draftKey(toolName, user, args.getString("draftId")));
            }
        }
        return toolRes;
    }

    /**
     * 草稿缓存 key，按工具与用户隔离。
     *
     * @param toolName
     * @param user
     * @param draftId
     * @return
     */
    public static String draftKey(String toolName, ID user, String draftId) {
        return DRAFT_KEY_PREFIX + toolName + ":" + user + ":" + draftId;
    }
}
