/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.JsonSchemaValidator;
import com.rebuild.core.configuration.NavManager;
import com.rebuild.core.configuration.general.BaseLayoutManager;
import com.rebuild.core.configuration.general.LayoutConfigService;
import com.rebuild.core.configuration.general.ShareToManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.AdminGuard;
import com.rebuild.core.privileges.UserService;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.parser.Parser;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * @author devezhao
 * @since 2026/8/27
 */
@Slf4j
public class BuildNavMenu implements Tool, AdminGuard {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    // 内置菜单可用值
    private static final Set<String> BUILTIN_VALUES = new HashSet<>(Arrays.asList(
            NavManager.NAV_PARENT, NavManager.NAV_FILEMRG, NavManager.NAV_FEEDS, NavManager.NAV_PROJECT,
            NavManager.NAV_CONTACT, NavManager.NAV_DASHBOARD, NavManager.NAV_APPROVAL, NavManager.NAV_DIVIDER));

    private static final String TYPE_BUILTIN = "BUILTIN";
    private static final String TYPE_ENTITY = "ENTITY";
    private static final String TYPE_URL = "URL";

    // 导航 URL 由浏览器直接跳转，此处拦截会破坏 HTML 属性的字符
    private static final Pattern PATT_UNSAFE_URL_CHAR = Pattern.compile("[\"'<>\\s\\u0000-\\u001f]");

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String name = StringUtils.trimToNull(args.getString("name"));
        if (name == null) {
            throw new KnownToolException("菜单名称 (name) 不能为空");
        }

        JSONArray config = args.getJSONArray("config");
        if (config == null || config.isEmpty()) {
            throw new KnownToolException("菜单数据 (config) 不能为空，请先用 GetConfigSchema(schema=nav-menu) 获取其结构定义");
        }

        // 菜单项校验（同时将实体标签转换为真实实体名）
        validateNavItems(config, "config");

        // Schema 兜底校验
        List<String> schemaErrors = JsonSchemaValidator.validateErrors(JsonSchemaValidator.NAV_MENU, config);
        if (schemaErrors != null && !schemaErrors.isEmpty()) {
            throw new KnownToolException("菜单数据不符合规范 : " + ToolHelper.joinErrors(schemaErrors)
                    + "。请修正后重试，可用 GetConfigSchema(schema=nav-menu) 查看完整定义");
        }

        // 导航菜单固定共享给全部用户
        ID editor = UserService.AIBOT_USER;

        Object[][] sameName = Application.createQueryNoFilter(
                        "select configId from LayoutConfig where belongEntity = ? and applyType = ? and configName = ?")
                .setParameter(1, "N")
                .setParameter(2, BaseLayoutManager.TYPE_NAV)
                .setParameter(3, name)
                .array();

        // 二次确认
        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("操作", "新建导航菜单（完整菜单结构，共享给全部用户）");
            changes.put("菜单名称", name);
            if (sameName.length > 0) changes.put("注意", "已存在同名导航菜单，新建后将共存，请确认是否需要");
            changes.put("菜单项数", config.size() + " 项");
            changes.put("菜单数据", config);
            return JSONUtils.toJSONObject(
                    new String[]{"status", "needConfirm", "changes", "message"},
                    new Object[]{"ok", true, changes,
                            "本次操作尚未执行。请先将改动清单完整转述给用户并征求确认，"
                                    + "用户明确同意后再以相同参数并设置 confirmed=true 重新调用本工具执行创建。"
                                    + "用户未确认或要求调整时不得执行创建"});
        }

        // 落库（导航无所属实体，固定 N）
        Record record = EntityHelper.forNew(EntityHelper.LayoutConfig, editor);
        record.setString("belongEntity", "N");
        record.setString("applyType", BaseLayoutManager.TYPE_NAV);
        record.setString("config", config.toJSONString());
        record.setString("shareTo", ShareToManager.SHARE_ALL);
        record.setString("configName", name);
        record = Application.getBean(LayoutConfigService.class).create(record);
        ID configId = record.getPrimary();

        log.info("NavMenu created via AI : {}", configId);

        // 现有导航菜单数（含本次新建）
        Object[] cnt = Application.createQueryNoFilter(
                        "select count(configId) from LayoutConfig where belongEntity = ? and applyType = ?")
                .setParameter(1, "N")
                .setParameter(2, BaseLayoutManager.TYPE_NAV)
                .unique();
        int navCount = cnt == null ? 1 : ((Number) cnt[0]).intValue();

        String message = String.format("已成功创建导航菜单 [%s]（共 %d 个菜单项），对未自定义导航的用户自动生效。"
                        + "系统目前共有 %d 个导航菜单，请点击左侧导航栏底部「个性化菜单」图标选用、启用或停用，请提醒用户核对菜单结构是否符合预期",
                name, config.size(), navCount);

        return JSONUtils.toJSONObject(
                new String[]{"status", "id", "name", "message"},
                new Object[]{"ok", configId.toLiteral(), name, message});
    }

    /**
     * 校验菜单项（递归处理子菜单），实体标签转换为真实实体名
     *
     * @param items
     * @param path
     */
    private void validateNavItems(JSONArray items, String path) {
        for (int i = 0; i < items.size(); i++) {
            String at = path + "[" + (i + 1) + "] ";
            JSONObject item = items.getJSONObject(i);
            if (item == null) throw new KnownToolException(at + "必须是对象");

            if (StringUtils.isBlank(item.getString("text"))) {
                throw new KnownToolException(at + "缺少 text（菜单显示文字）");
            }

            String type = StringUtils.upperCase(StringUtils.trim(item.getString("type")));
            String value = item.getString("value");
            if (StringUtils.isBlank(type) || StringUtils.isBlank(value)) {
                throw new KnownToolException(at + "缺少 type 或 value");
            }

            JSONArray sub = item.getJSONArray("sub");

            if (TYPE_BUILTIN.equals(type)) {
                if (!BUILTIN_VALUES.contains(value)) {
                    throw new KnownToolException(at + "无效的内置菜单值 : " + value
                            + "，可用值: " + StringUtils.join(BUILTIN_VALUES, ", "));
                }
                if (NavManager.NAV_PARENT.equals(value)) {
                    if (sub == null || sub.isEmpty()) {
                        throw new KnownToolException(at + "$PARENT$（父菜单）必须包含 sub 子菜单");
                    }
                    validateNavItems(sub, at + "sub");
                } else if (sub != null && !sub.isEmpty()) {
                    throw new KnownToolException(at + "仅 $PARENT$（父菜单）可包含 sub 子菜单");
                }

            } else if (TYPE_ENTITY.equals(type)) {
                Entity entity = ToolHelper.resolveEntity(value);
                if (entity == null) {
                    throw new KnownToolException(at + "未知实体 : " + value + ToolHelper.suggestEntity(value));
                }
                item.put("value", entity.getName());
                if (sub != null && !sub.isEmpty()) {
                    throw new KnownToolException(at + "仅 $PARENT$（父菜单）可包含 sub 子菜单");
                }

            } else if (TYPE_URL.equals(type)) {
                String url = value;
                String bindEntity = null;

                // 可选 ::Entity 绑定权限
                int idx = value.indexOf("::");
                if (idx >= 0) {
                    url = value.substring(0, idx);
                    bindEntity = value.substring(idx + 2);
                    if (StringUtils.isBlank(bindEntity)) {
                        throw new KnownToolException(at + "URL 绑定的实体不能为空，格式应为「URL::实体名」或仅「URL」");
                    }
                    Entity entity = ToolHelper.resolveEntity(bindEntity);
                    if (entity == null) {
                        throw new KnownToolException(at + "URL 绑定的实体无效 : " + bindEntity + ToolHelper.suggestEntity(bindEntity));
                    }
                    bindEntity = entity.getName();
                }

                validateNavUrl(at, url);
                item.put("value", bindEntity == null ? url : url + "::" + bindEntity);

                if (sub != null && !sub.isEmpty()) {
                    throw new KnownToolException(at + "仅 $PARENT$（父菜单）可包含 sub 子菜单");
                }

            } else {
                throw new KnownToolException(at + "type 必须为 BUILTIN/ENTITY/URL : " + type);
            }
        }
    }

    /**
     * 校验导航 URL。菜单固定共享给全部用户，需拦截脚本协议与非法字符
     *
     * @param at
     * @param url
     */
    private void validateNavUrl(String at, String url) {
        if (StringUtils.isBlank(url)) {
            throw new KnownToolException(at + "URL 不能为空");
        }

        // 先做 HTML 实体解码，避免 &#58; 等编码绕过协议判断
        String decoded = Parser.unescapeEntities(url, true).trim();
        if (decoded.replace('\\', '/').startsWith("//")) {
            throw new KnownToolException(at + "不支持协议相对地址（以 // 开头）: " + url);
        }

        String lower = decoded.toLowerCase();
        for (String scheme : new String[]{"javascript:", "data:", "vbscript:", "file:"}) {
            if (lower.startsWith(scheme)) {
                throw new KnownToolException(at + "不允许的 URL 协议 : " + scheme
                        + "，仅支持 http(s):// 或站内相对路径（如 /app/Account/list）");
            }
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://") && !lower.startsWith("/")) {
            throw new KnownToolException(at + "URL 仅支持 http(s):// 或站内相对路径（如 /app/Account/list）: " + url);
        }
        if (PATT_UNSAFE_URL_CHAR.matcher(decoded).find() || PATT_UNSAFE_URL_CHAR.matcher(url).find()) {
            throw new KnownToolException(at + "URL 含非法字符（引号、尖括号、空白或控制字符）: " + url);
        }
    }
}
