/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.aibot2.service.AibotConfigService;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static com.rebuild.core.aibot2.service.AibotConfigManager.TYPE_AIBOT_USERMEMORY;

/**
 * @author devezhao
 * @since 2026/8/13
 */
@Slf4j
public class UserMemory implements Tool {

    private static final int MAX_MEMORIES = 30;
    private static final int MAX_CONTENT_LENGTH = 150;

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String action = args.getString("action");
        if (StringUtils.isBlank(action)) {
            throw new KnownToolException("action 参数不能为空，可选值: add/update/delete/clear/list");
        }

        ID user = UserContextHolder.getUser();
        String message;
        switch (action) {
            case "add": {
                String content = args.getString("content");
                if (StringUtils.isBlank(content)) {
                    throw new KnownToolException("add 操作必须提供 content 参数（记忆内容）");
                }
                Integer level = args.getInteger("level");
                JSONObject addResult = add(user, content, level == null ? 2 : level);
                return JSONUtils.toJSONObject(
                        new String[]{"status", "message", "id"},
                        new Object[]{"ok", addResult.getString("message"), addResult.getString("id")});
            }
            case "update": {
                Integer no = args.getInteger("no");
                String oldContent = args.getString("oldContent");
                String content = args.getString("content");
                if (StringUtils.isBlank(content)) {
                    throw new KnownToolException("update 操作必须提供 content 参数（新内容）");
                }
                if (no == null && StringUtils.isBlank(oldContent)) {
                    throw new KnownToolException("update 操作必须提供 no 或 oldContent 参数（可先通过 list 查看）");
                }
                message = update(user, no, oldContent, content, args.getInteger("level"));
                break;
            }
            case "delete": {
                List<Integer> nos = ToolHelper.resolveNos(args.get("no"));
                String content = args.getString("content");
                if (nos.isEmpty() && StringUtils.isBlank(content)) {
                    throw new KnownToolException("delete 操作必须提供 no 或 content 参数（可先通过 list 查看）");
                }
                message = delete(user, nos, content);
                break;
            }
            case "clear": {
                message = clear(user);
                break;
            }
            case "list": {
                message = list(user);
                break;
            }
            default:
                throw new KnownToolException("无效的 action: " + action + "，可选值: add/update/delete/clear/list");
        }

        return JSONUtils.toJSONObject(
                new String[]{"status", "message"},
                new Object[]{"ok", message});
    }

    /**
     * @param user
     * @param content
     * @param level
     * @return
     */
    private JSONObject add(ID user, String content, int level) {
        content = CommonsUtils.maxstr(StringUtils.trim(content), MAX_CONTENT_LENGTH);
        level = clampLevel(level);

        // 相同内容不重复占用名额，必要时提升档位
        for (ConfigBean cb : AibotConfigManager.instance.getUserMemoryConfigs(user)) {
            if (!content.equals(cb.getString("content"))) continue;

            int oldLevel = cb.getInteger("level");
            int newLevel = Math.min(oldLevel, level);
            if (newLevel != oldLevel) {
                Record r = EntityHelper.forUpdate(cb.getID("id"), user, false);
                r.setString("config", newMemoryConfig(content, newLevel).toJSONString());
                Application.getBean(AibotConfigService.class).update(r);
            }

            JSONObject ret = new JSONObject(true);
            ret.put("message", String.format("已有相同记忆（第 %d 档），未重复添加\n%s",
                    newLevel, capacity(user)));
            ret.put("id", cb.getID("id").toLiteral());
            return ret;
        }

        Record r = EntityHelper.forNew(EntityHelper.AibotConfig, user);
        r.setString("type", TYPE_AIBOT_USERMEMORY);
        r.setString("config", newMemoryConfig(content, level).toJSONString());
        r = Application.getBean(AibotConfigService.class).create(r);
        ID memoryId = r.getPrimary();

        // 超限自动移除：level 数值最大（最低档）者优先，同档按 createdOn 最旧者优先
        StringBuilder removed = new StringBuilder();
        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user);
        while (memories.length > MAX_MEMORIES) {
            ConfigBean worst = null;
            for (ConfigBean cb : memories) {
                if (worst == null
                        || cb.getInteger("level") > worst.getInteger("level")
                        || (cb.getInteger("level").equals(worst.getInteger("level"))
                        && ((Date) cb.getObject("createdOn")).before((Date) worst.getObject("createdOn")))) {
                    worst = cb;
                }
            }

            Application.getBean(AibotConfigService.class).delete(worst.getID("id"));
            if (removed.length() > 0) removed.append("；");
            removed.append(worst.getString("content"));

            memories = AibotConfigManager.instance.getUserMemoryConfigs(user);
        }

        String message = String.format("已记住（第 %d 档）：%s\n%s", level, content, capacity(user));
        if (removed.length() > 0) {
            message += String.format("\n注意：记忆数量已达上限（%d 条），已自动移除最低档位的记忆：%s",
                    MAX_MEMORIES, removed);
        }

        JSONObject ret = new JSONObject(true);
        ret.put("message", message);
        ret.put("id", memoryId.toLiteral());
        return ret;
    }

    /**
     * 按序号或旧内容定位并修改记忆（按内容匹配找到多条取最新一条）
     *
     * @param user
     * @param no 序号（对应 list 结果中的编号）
     * @param oldContent
     * @param content
     * @param level
     * @return
     */
    private String update(ID user, Integer no, String oldContent, String content, Integer level) {
        if (StringUtils.isBlank(content)) {
            throw new KnownToolException("更新失败：请提供新内容（content）");
        }

        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user);
        ConfigBean target = null;
        if (no != null) {
            target = byNo(memories, no);
            if (target == null) {
                throw new KnownToolException(String.format(
                        "序号 %d 无效（当前共 %d 条记忆），请先通过 list 查看", no, memories.length));
            }
        } else {
            for (ConfigBean cb : memories) {
                if (StringUtils.isNotBlank(oldContent) && oldContent.equals(cb.getString("content"))) {
                    target = cb;
                    break;
                }
            }
        }
        if (target == null) {
            throw new KnownToolException(String.format(
                    "未找到内容为「%s」的记忆，请先通过 list 查看当前记忆", oldContent));
        }

        String newContent = CommonsUtils.maxstr(StringUtils.trim(content), MAX_CONTENT_LENGTH);
        JSONObject config = newMemoryConfig(newContent,
                level != null ? level : target.getInteger("level"));

        Record r = EntityHelper.forUpdate(target.getID("id"), user, false);
        r.setString("config", config.toJSONString());
        Application.getBean(AibotConfigService.class).update(r);

        return String.format("已更新记忆：%s\n%s", newContent, capacity(user));
    }

    /**
     * 按序号或内容匹配删除记忆。
     * nos 支持单个或多个序号，传多个时先按同一份列表快照解析全部序号再统一删除，
     * 避免删除过程中序号重排导致后续序号失效；按内容匹配时找到多条全部删除
     *
     * @param user
     * @param nos 序号列表（对应 list 结果中的编号）
     * @param content
     * @return
     */
    private String delete(ID user, List<Integer> nos, String content) {
        if (content != null) content = StringUtils.trim(content);

        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user);

        if (!nos.isEmpty()) {
            List<ConfigBean> targets = new ArrayList<>();
            for (Integer no : nos) {
                ConfigBean target = byNo(memories, no);
                if (target == null) {
                    throw new KnownToolException(String.format(
                            "序号 %d 无效（当前共 %d 条记忆），请先通过 list 查看", no, memories.length));
                }
                if (!targets.contains(target)) targets.add(target);
            }

            List<String> deleted = new ArrayList<>();
            for (ConfigBean target : targets) {
                Application.getBean(AibotConfigService.class).delete(target.getID("id"));
                deleted.add(target.getString("content"));
            }
            return deleted.size() == 1
                    ? String.format("已删除记忆：%s\n%s", deleted.get(0), capacity(user))
                    : String.format("已删除 %d 条记忆：%s\n%s", deleted.size(),
                    StringUtils.join(deleted, "；"), capacity(user));
        }

        int count = 0;
        for (ConfigBean cb : memories) {
            if (content != null && content.equals(cb.getString("content"))) {
                Application.getBean(AibotConfigService.class).delete(cb.getID("id"));
                count++;
            }
        }
        if (count == 0) {
            throw new KnownToolException(String.format(
                    "未找到内容为「%s」的记忆，请先通过 list 查看当前记忆", content));
        }

        return String.format("已删除记忆：%s\n%s", content, capacity(user));
    }

    /**
     * 清空当前用户的全部记忆
     */
    private String clear(ID user) {
        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user);
        if (ArrayUtils.isEmpty(memories)) return "暂无用户记忆，无需清空";

        for (ConfigBean cb : memories) {
            Application.getBean(AibotConfigService.class).delete(cb.getID("id"));
        }
        return String.format("已清空 %d 条用户记忆", memories.length);
    }

    /**
     * @return 当前记忆数量与上限
     */
    private String capacity(ID user) {
        int count = AibotConfigManager.instance.getUserMemoryConfigs(user).length;
        return String.format("当前记忆 %d/%d 条", count, MAX_MEMORIES);
    }

    /**
     * 按序号定位记忆（序号与 list 结果的展示顺序一致）
     *
     * @param memories
     * @param no
     * @return
     */
    private ConfigBean byNo(ConfigBean[] memories, int no) {
        if (no < 1 || no > memories.length) return null;
        return memories[no - 1];
    }

    /**
     * @param user
     * @return
     */
    private String list(ID user) {
        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user);
        if (ArrayUtils.isEmpty(memories)) return String.format("暂无用户记忆（上限 %d 条）", MAX_MEMORIES);

        StringBuilder sb = new StringBuilder(String.format(
                "当前用户记忆（共 %d/%d 条，按记录时间由新到旧）：\n", memories.length, MAX_MEMORIES));
        for (int i = 0; i < memories.length; i++) {
            ConfigBean cb = memories[i];
            sb.append(String.format("%d. [第 %d 档] %s",
                    i + 1, cb.getInteger("level"), cb.getString("content")));
            if (i < memories.length - 1) sb.append("\n");
        }
        return sb.toString();
    }

    /**
     * @param content
     * @param level
     * @return
     */
    private static JSONObject newMemoryConfig(String content, int level) {
        JSONObject config = new JSONObject();
        config.put("content", content);
        config.put("level", clampLevel(level));
        return config;
    }

    private static int clampLevel(int level) {
        if (level < 1) return 1;
        if (level > 3) return 3;
        return level;
    }
}
