/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.configuration;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.user.PageTokenVerify;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.RoleService;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.service.dashboard.DashboardManager;
import com.rebuild.core.service.project.ProjectManager;
import com.rebuild.core.support.KVStorage;
import com.rebuild.core.support.License;
import com.rebuild.core.support.i18n.I18nUtils;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.web.robot.approval.ApprovalHubController;
import com.rebuild.web.todo.TodoController;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.rebuild.core.metadata.MetadataHelper.getEntity;

/**
 * 导航渲染
 *
 * @author devezhao
 * @since 2020/6/16
 */
@Slf4j
public class NavBuilder extends NavManager {

    public static final NavBuilder instance = new NavBuilder();

    private NavBuilder() {}

    // 新建项目
    private static final JSONObject NAV_PROJECT__ADD = JSONUtils.toJSONObject(
            NAV_ITEM_PROPS,
            new String[]{"plus", "添加项目", "BUILTIN", NAV_PROJECT + "--add"}
    );
    // 项目所在位置
    private static final int NAV_PROJECT__INDEX = 4;

    // 新建微应用
    private static final JSONObject NAV_MINAPP__MANAGE = JSONUtils.toJSONObject(
            NAV_ITEM_PROPS,
            new String[]{"plus", "添加微应用", "BUILTIN", NAV_MINAPP + "--manage"}
    );

    private static final Pattern PATT_LISTURL437 = Pattern.compile("/app/(\\w+)/(list|view|form)");

    // 内建菜单默认图标
    private static final Map<String, String> NAV_BUILTIN_ICONS = new HashMap<>();
    static {
        for (Object nav : NAVS_DEFAULT) {
            JSONObject n = (JSONObject) nav;
            NAV_BUILTIN_ICONS.put(n.getString("value"), n.getString("icon"));
        }
        NAV_BUILTIN_ICONS.put(NAV_DASHBOARD, "chart");
        NAV_BUILTIN_ICONS.put(NAV_PARENT, "menu");
    }

    /**
     * 获取指定用户的导航菜单
     *
     * @param user
     * @return
     */
    public JSONArray getUserNav(ID user) {
        return getUserNav(user, null);
    }

    /**
     * 获取指定用户的制定导航菜单
     *
     * @param user
     * @param useNav
     * @return
     */
    public JSONArray getUserNav(ID user, String useNav) {
        JSONArray navs = getUserNav42(user, useNav);

        // v4.2
        for (Object item : navs) {
            JSONArray s = ((JSONObject) item).getJSONArray("sub");
            if (CollectionUtils.isNotEmpty(s)) {
                s = (JSONArray) I18nUtils.replaceLP(s, "text");
                ((JSONObject) item).put("sub", s);
            }
        }
        return (JSONArray) I18nUtils.replaceLP(navs, "text");
    }

    /**
     * @param user
     * @param useNav
     * @return
     */
    private JSONArray getUserNav42(ID user, String useNav) {
        ConfigBean config = null;

        if (useNav != null) {
            ID useNavId;
            if ((useNavId = MetadataHelper.checkSpecEntityId(useNav, EntityHelper.LayoutConfig)) != null) {
                Object[][] cached = getAllConfig(null, TYPE_NAV);
                // fix: 3.7.5 原本共享为可见现在不共享了
                for (Object[] c : cached) {
                    if (c[0].equals(useNavId)) {
                        boolean allowUse = UserHelper.isAdmin(user) || isShareTo((String) c[1], user);
                        if (!allowUse) useNavId = null;
                        break;
                    }
                }

                if (useNavId != null) config = findConfigBean(cached, useNavId);
            }
        }

        if (config == null) {
            config = getLayoutOfNav(user);
        }
        if (config == null) {
            JSONArray useDefault = useBlankNav(user);
            ((JSONObject) useDefault.get(NAV_PROJECT__INDEX)).put("sub", buildAvailableProjects(user));
            for (Object item : useDefault) {
                JSONObject nav = (JSONObject) item;
                if (NAV_MINAPP.equals(nav.getString("value"))) {
                    nav.put("sub", buildAvailableMinApps(user));
                    break;
                }
            }
            return useDefault;
        }

        // 过滤
        JSONArray navs = (JSONArray) config.getJSON("config");
        for (Iterator<Object> iter = navs.iterator(); iter.hasNext(); ) {
            JSONObject nav = (JSONObject) iter.next();
            JSONArray subNavs = nav.getJSONArray("sub");

            // 父级菜单
            if (subNavs != null && !subNavs.isEmpty()) {
                fixNavIcon(nav, nav.getString("value"));

                for (Iterator<Object> subIter = subNavs.iterator(); subIter.hasNext(); ) {
                    JSONObject subNav = (JSONObject) subIter.next();
                    if (isFilterNavItem(subNav, user)) {
                        subIter.remove();
                    } else if (NAV_MINAPP.equals(subNav.getString("value"))) {
                        subNav.put("sub", buildAvailableMinApps(user));
                    }
                }

                // 无子级，移除主菜单
                if (subNavs.isEmpty()) iter.remove();

            } else if (isFilterNavItem(nav, user)) {
                iter.remove();
            } else if (NAV_PROJECT.equals(nav.getString("value"))) {
                nav.put("sub", buildAvailableProjects(user));
            } else if (NAV_DASHBOARD.equals(nav.getString("value"))) {
                nav.put("sub", buildAvailableDashboards(user));
            } else if (NAV_MINAPP.equals(nav.getString("value"))) {
                nav.put("sub", buildAvailableMinApps(user));
            }
        }

        PTOKEN_IFNEED.remove();
        return navs;
    }

    private static final ThreadLocal<String> PTOKEN_IFNEED = new ThreadLocal<>();

    /**
     * 是否需要过滤掉
     *
     * @param item
     * @param user
     * @return
     */
    private boolean isFilterNavItem(JSONObject item, ID user) {
        String type = item.getString("type");
        String value = item.getString("value");

        fixNavIcon(item, value);

        // 内置导航无需实体校验（可能被保存为 BUILTIN 或 ENTITY 类型）
        if (NAV_FEEDS.equals(value) || NAV_FILEMRG.equals(value) || NAV_PROJECT.equals(value)
                || NAV_CONTACT.equals(value) || NAV_DASHBOARD.equals(value) || NAV_DIVIDER.equals(value)
                || NAV_MINAPP.equals(value) || NAV_APPROVAL.equals(value) || NAV_TODO.equals(value)) {
            return false;
        }

        if ("ENTITY".equalsIgnoreCase(type)) {
            if (NAV_PARENT.equals(value)) {
                return true;
            } else if (!MetadataHelper.containsEntity(value)) {
                log.warn("Unknown entity in nav : {}", value);
                return true;
            }

            return !Application.getPrivilegesManager().allowRead(user, getEntity(value).getEntityCode());

        } else if ("URL".equals(type)) {
            value = PageTokenVerify.replacePageToken(value, user);
            item.put("value", value);

            String bindUrl = value;
            String bindEntity = null;

            // v4.3.7 `/app/xxx/list` 自动绑定
            String listUrl = value.split("[?]")[0];
            Matcher m = PATT_LISTURL437.matcher(listUrl);
            if (m.matches() && m.groupCount() > 0) {
                bindEntity = m.group(1);
            }
            // URL 绑定实体权限 https://juejin.cn/post/7045494433797652511
            // 如 https://www.baidu.com/::ENTITY_NAME
            else if (value.contains("::") || value.contains("%3A%3A")) {
                String[] ss = value.contains("::") ? value.split("::") : value.split("%3A%3A");
                if (ss.length >= 2) {
                    bindEntity = ss[ss.length - 1];
                    ss[ss.length - 1] = null;
                    bindUrl = StringUtils.join(ss, "");
                }
            }

            if (bindEntity != null && MetadataHelper.containsEntity(bindEntity)) {
                item.put("value", bindUrl);

                Entity e = getEntity(bindEntity);
                if (e.getMainEntity() != null) e = e.getMainEntity();
                return !Application.getPrivilegesManager().allowRead(user, e.getEntityCode());
            }
        }

        return false;
    }

    /**
     * 菜单图标兜底
     *
     * @param item
     * @param value
     */
    private static void fixNavIcon(JSONObject item, String value) {
        String icon = StringUtils.defaultIfBlank(item.getString("icon"), "texture");
        if (!"texture".equals(icon)) return;

        String fix = NAV_BUILTIN_ICONS.get(value);
        boolean maybeEntity = !"URL".equalsIgnoreCase(item.getString("type"))
                && !value.contains("/") && !value.contains(":");
        if (fix == null && maybeEntity && MetadataHelper.containsEntity(value)) {
            fix = EasyMetaFactory.valueOf(value).getIcon();
        }
        if (StringUtils.isNotBlank(fix) && !"texture".equals(fix)) item.put("icon", fix);
    }

    /**
     * 动态获取项目菜单
     *
     * @param user
     * @return
     */
    private JSONArray buildAvailableProjects(ID user) {
        ConfigBean[] projects = ProjectManager.instance.getAvailable(user);
        // 排序 a-z
        Arrays.sort(projects, Comparator.comparing(o -> o.getString("projectName")));

        JSONArray navsOfProjects = new JSONArray();
        JSONArray navsOfProjectsArchived = new JSONArray();
        for (ConfigBean e : projects) {
            JSONObject item = JSONUtils.toJSONObject(
                    NAV_ITEM_PROPS,
                    new Object[] { e.getString("iconName"), e.getString("projectName"), NAV_PROJECT, e.getID("id") });
            if (e.getInteger("status") == ProjectManager.STATUS_ARCHIVED) {
                navsOfProjectsArchived.add(item);
            } else {
                navsOfProjects.add(item);
            }
        }

        // 归档的
        if (!navsOfProjectsArchived.isEmpty()) {
            navsOfProjects.add(JSONUtils.toJSONObject(
                    NAV_ITEM_PROPS,
                    new String[] { null, Language.L("已归档"), NAV_DIVIDER, "ARCHIVED" }));
            navsOfProjects.addAll(navsOfProjectsArchived);
        }

        // 管理员显示新建项目入口
        if (UserHelper.isAdmin(user)) {
            navsOfProjects.add(NAV_PROJECT__ADD.clone());
        }
        return navsOfProjects;
    }

    /**
     * 动态获取微应用菜单
     *
     * @param user
     * @return
     */
    private JSONArray buildAvailableMinApps(ID user) {
        JSONArray navsOfMinApps = new JSONArray();
        for (ConfigBean cb : AibotConfigManager.instance.listMinAppsForUser(user)) {
            JSONObject config = (JSONObject) cb.getJSON("config");
            navsOfMinApps.add(JSONUtils.toJSONObject(
                    NAV_ITEM_PROPS,
                    new Object[]{
                            StringUtils.defaultIfBlank(config.getString("icon"), "mdi-shimmer"),
                            cb.getString("name"),
                            NAV_MINAPP,
                            cb.getID("id")}));
        }

        // 管理员显示管理入口
        if (UserHelper.isAdmin(user)) {
            navsOfMinApps.add(NAV_MINAPP__MANAGE.clone());
        }
        return navsOfMinApps;
    }

    /**
     * 动态获取仪表盘菜单
     *
     * @param user
     * @return
     */
    private JSONArray buildAvailableDashboards(ID user) {
        JSONArray dashs = (JSONArray) DashboardManager.instance.getAvailable(user, false);
        if (dashs == null || dashs.isEmpty()) return JSONUtils.EMPTY_ARRAY;

        JSONArray itemsOfNav = new JSONArray();
        for (Object d : dashs) {
            JSONArray dash = (JSONArray) d;
            JSONObject item = JSONUtils.toJSONObject(
                    NAV_ITEM_PROPS,
                    new Object[]{"--", dash.getString(4), NAV_DASHBOARD, dash.getString(0)});
            itemsOfNav.add(item);
        }
        return itemsOfNav;
    }

    /**
     * 获取顶部菜单
     *
     * @param user
     * @return
     */
    public List<Object[]> getAllowTopNav(ID user) {
        String topNav = KVStorage.getCustomValue("TopNav32");
        if (!JSONUtils.wellFormat(topNav)) return null;

        JSONArray sets = JSON.parseArray(topNav);
        if (sets.isEmpty()) return null;

        final boolean isAdmin = UserHelper.isAdmin(user);
        final Object[][] alls = getAllConfig(null, TYPE_NAV);

        List<Object[]> allow = new ArrayList<>();
        for (Object nd : sets) {
            JSONArray ndAnd = (JSONArray) nd;
            String nav = ndAnd.getString(0);
            String dash = ndAnd.getString(1);

            ID useNav = ID.isId(nav) ? ID.valueOf(nav) : null;
            if (useNav == null) continue;

            for (Object[] d : alls) {
                if (!useNav.equals(d[0])) continue;

                // 管理员、有共享的
                if ((isAdmin && RoleService.ADMIN_ROLE.equals(d[5])) || isShareTo((String) d[1], user)) {
                    ID useDash = ID.isId(dash) ? ID.valueOf(dash) : null;
                    String useLabel = StringUtils.defaultIfBlank((String) d[4], Language.L("未命名"));
                    allow.add(new Object[]{useNav, useDash, I18nUtils.LP(useLabel)});
                    break;
                }
            }
        }

        // fix:4.4 自己的/我的
        if (!isAdmin) {
            for (Object[] d : alls) {
                if (UserHelper.isSelf(user, (ID) d[2])) {
                    allow.add(0, new Object[]{d[0], null, Language.L("我的")});
                    break;
                }
            }
        }

        return allow;
    }

    // -- PORTAL RENDER

    /**
     * 左侧菜单
     *
     * @param request
     * @param activeNav
     * @return
     */
    public static String renderNav(HttpServletRequest request, String activeNav) {
        try {
            return renderNav2(request, activeNav);
        } catch (Exception ex) {
            log.error("Error on `renderNav`", ex);
            return "<!-- ERROR : " + CommonsUtils.getRootMessage(ex) + " -->";
        }
    }

    static String renderNav2(HttpServletRequest request, String activeNav) {
        if (activeNav == null) activeNav = "dashboard-home";

        ID user = AppUtils.getRequestUser(request);
        String useNav = ServletUtils.readCookie(request, "AppHome.Nav");
        JSONArray navs = License.isRbvAttached()
                ? instance.getUserNav(user, useNav)
                : instance.getUserNav(user);

        StringBuilder navsHtml = new StringBuilder();
        for (Object item : navs) {
            navsHtml.append(renderNavItem((JSONObject) item, activeNav)).append('\n');
        }
        return navsHtml.toString();
    }

    static String renderNavItem(JSONObject item, String activeNav) {
        final String navType = item.getString("type");
        final boolean isUrlType = "URL".equals(navType);
        String navName = item.getString("value");
        String navUrl = item.getString("value");

        String navEntity = null;

        boolean isOutUrl = isUrlType && CommonsUtils.isExternalUrl(navUrl);
        if (isUrlType) {
            navName = "nav_url-" + navName.hashCode();

            if (isOutUrl) {
                navUrl = AppUtils.getContextPath("/commons/url-safe?url=" + CodecUtils.urlEncode(navUrl));
            } else {
                navUrl = AppUtils.getContextPath(navUrl);
            }

        } else if (NAV_FEEDS.equals(navName)) {
            navName = "nav_entity--FEEDS";
            navUrl = AppUtils.getContextPath("/feeds/home");

        } else if (NAV_FILEMRG.equals(navName)) {
            navName = "nav_entity--ATTACHMENT";
            navUrl = AppUtils.getContextPath("/files/home");

        } else if (NAV_CONTACT.equals(navName)) {
            navName = "nav_entity--CONTACTS";
            navUrl = AppUtils.getContextPath("/contacts/home");

        } else if (NAV_PROJECT.equals(navName)) {
            navName = "nav_entity--PROJECT";
            navUrl = AppUtils.getContextPath("/project/search");

        } else if (NAV_PROJECT.equals(navType)) {
            navName = "nav_project-" + navName;
            navUrl = String.format("%s/project/%s/tasks", AppUtils.getContextPath(), navUrl);

        } else if (navName.startsWith(NAV_PROJECT)) {
            navName = "nav_project-add";
            navUrl = AppUtils.getContextPath("/admin/projects");

        } else if (NAV_DASHBOARD.equals(navType)) {
            navName = "nav_dashboard-" + navName;
            navUrl = String.format("%s/dashboard/home?d=%s", AppUtils.getContextPath(), navUrl);

        } else if (NAV_DASHBOARD.equals(navName)) {
            navName = "nav_dashboard-DASHBOARD";
            navUrl = String.format("%s/dashboard/home", AppUtils.getContextPath());

        } else if (NAV_APPROVAL.equals(navName)) {
            navName = "nav_entity--APPROVAL";
            navUrl = String.format("%s/approval/home", AppUtils.getContextPath());
            // 审批中心待办角标
            item.put("filter", ApprovalHubController.FILTER_BADGE);
            item.put("filterBadge", true);

        } else if (NAV_TODO.equals(navName)) {
            navName = "nav_entity--TODO";
            navUrl = String.format("%s/todo/home", AppUtils.getContextPath());
            // 任务中心待办角标
            item.put("filter", TodoController.FILTER_BADGE);
            item.put("filterBadge", true);

        } else if (NAV_MINAPP.equals(navType)) {
            navName = "nav_minapp-" + navName;
            navUrl = AppUtils.getContextPath("/pages/minapp/" + navUrl + "?frame=1");

        } else if (NAV_MINAPP.equals(navName)) {
            navName = "nav_entity--MINAPP";
            navUrl = AppUtils.getContextPath("/pages/minapp");

        } else if (navName.startsWith(NAV_MINAPP)) {
            navName = "nav_minapp--add";
            navUrl = AppUtils.getContextPath("/admin/aibot2/minapps");

        } else if (NAV_DIVIDER.equals(navName)) {
            navUrl = NAV_DIVIDER;

        } else {
            navEntity = navName;
            navName = "nav_entity-" + navName;
            navUrl = AppUtils.getContextPath("/app/" + navUrl + "/list");
        }

        String iconClazz = StringUtils.defaultIfBlank(item.getString("icon"), "texture");
        if (iconClazz.startsWith("mdi-")) iconClazz = "mdi " + iconClazz;
        else iconClazz = "zmdi zmdi-" + iconClazz;

        String navText = item.getString("text");
        navText = CommonsUtils.escapeHtml(navText);

        JSONArray subNavs = null;
        if (activeNav != null) {
            subNavs = item.getJSONArray("sub");
        }

        String navItemHtml;
        if (NAV_DIVIDER.equals(navType) || NAV_DIVIDER.equals(navUrl)) {
            navItemHtml = "<li class=\"divider\">" + navText;
        } else {
            String parentClass = " parent";
            if (item.getBooleanValue("open")) parentClass += " open";

            // v3.9 No icon
            String iconHtml = String.format("<i class=\"icon %s\"></i>", iconClazz);
            if ("zmdi zmdi---".equals(iconClazz)) iconHtml = "";

            // v4.3 Filter badge
            String filterHtml = StringUtils.defaultIfBlank(item.getString("filter"), "");
            if (ID.isId(filterHtml)) {
                if (item.getBooleanValue("filterBadge")) {
                    filterHtml = String.format("<span class=\"badge badge-primary\" data-filter=\"%s\"></span>", filterHtml);
                } else {
                    filterHtml = String.format("<span class=\"hide\" data-filter=\"%s\"></span>", filterHtml);
                }
            }

            navItemHtml = String.format(
                    "<li class=\"%s\" data-entity=\"%s\"><a href=\"%s\" target=\"%s\">%s<span>%s</span>%s</a>",
                    navName + (subNavs == null ? StringUtils.EMPTY : parentClass),
                    navEntity == null ? StringUtils.EMPTY : navEntity,
                    subNavs == null ? navUrl : "###",
                    isOutUrl ? "_blank" : "_self",
                    iconHtml, navText, filterHtml);
        }

        StringBuilder navHtml = new StringBuilder(navItemHtml);

        if (subNavs != null) {
            StringBuilder subHtml = new StringBuilder()
                    .append("<ul class=\"sub-menu\"><li class=\"title\">")
                    .append(navText)
                    .append("</li><li class=\"nav-items\"><div class=\"content\"><ul class=\"sub-menu-ul\">");

            for (Object o : subNavs) {
                JSONObject subNav = (JSONObject) o;
                subHtml.append(renderNavItem(subNav, null));
            }
            if (subNavs.isEmpty()) subHtml.append(String.format("<li><a class=\"text-muted\">%s</a></li>", Language.L("暂无可用")));

            subHtml.append("</ul></div></li></ul>");
            navHtml.append(subHtml);
        }
        navHtml.append("</li>");

        if (activeNav != null) {
            Document navBody = Jsoup.parseBodyFragment(navHtml.toString());
            for (Element nav : navBody.select("." + activeNav)) {
                nav.addClass("active");
                if (activeNav.startsWith("nav_entity-") || activeNav.startsWith("nav_project-")
                        || activeNav.startsWith("nav_minapp-")) {
                    Element navParent = nav.parent();
                    if (navParent != null && navParent.hasClass("sub-menu-ul")) {
                        //noinspection ConstantConditions
                        navParent.parent().parent().parent().parent().addClass("open active");
                    }
                }
            }
            //noinspection ConstantConditions
            return navBody.selectFirst("li").outerHtml();
        }
        return navHtml.toString();
    }

    /**
     * 顶部菜单
     *
     * @param request
     * @return
     */
    public static String renderTopNav(HttpServletRequest request) {
        try {
            return renderTopNav2(request);
        } catch (Exception ex) {
            log.error("Error on `renderTopNav`", ex);
            return "<!-- ERROR : " + CommonsUtils.getRootMessage(ex) + " -->";
        }
    }

    static String renderTopNav2(HttpServletRequest request) {
        List<Object[]> topNav = instance.getAllowTopNav(AppUtils.getRequestUser(request));
        if (topNav == null || topNav.isEmpty()) return StringUtils.EMPTY;

        StringBuilder topNavHtml = new StringBuilder();

        for (Object[] nd : topNav) {
            String url = AppUtils.getContextPath("/app/home?def=" + nd[0]);
            if (nd[1] != null) url += ":" + nd[1];

            topNavHtml.append(String.format(
                    "<li class=\"nav-item\" data-id=\"%s\"><a class=\"nav-link text-ellipsis\" href=\"%s\">%s</a></li>",
                    nd[0], url, CommonsUtils.escapeHtml(nd[2])));
        }
        return topNavHtml.toString();
    }
}
