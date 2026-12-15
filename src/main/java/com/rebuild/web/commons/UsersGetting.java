/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.commons;

import cn.devezhao.bizz.security.member.BusinessUnit;
import cn.devezhao.bizz.security.member.Member;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.UserFilters;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.bizz.Department;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.service.general.QuickCodeReindexTask;
import com.rebuild.core.support.License;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.JSONUtils;
import com.rebuild.web.BaseController;
import com.rebuild.web.EntityParam;
import com.rebuild.web.InvalidParameterException;
import org.apache.commons.lang.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.rebuild.core.privileges.UserService.AIBOT_USER;
import static com.rebuild.core.privileges.bizz.ZeroEntry.AllowAtAllUsers;
import static com.rebuild.core.privileges.bizz.ZeroEntry.AllowUseAiBot;
import static com.rebuild.core.service.feeds.BaseFeedsService.USER_ALLS;

/**
 * 用户/部门/角色/团队 获取
 *
 * @author devezhao
 * @since 2019/05/25
 */
@RestController
@RequestMapping("/commons/search/")
public class UsersGetting extends BaseController {

    @GetMapping("users")
    public JSON loadUsers(HttpServletRequest request) {
        final String type = getParameter(request, "type", "User");
        final String query = StringUtils.trim(getParameter(request, "q"));

        Member[] members;
        if ("User".equalsIgnoreCase(type)) {
            members = Application.getUserStore().getAllUsers();
        } else if ("Department".equalsIgnoreCase(type)) {
            members = Application.getUserStore().getAllDepartments();
        } else if ("Role".equalsIgnoreCase(type)) {
            members = Application.getUserStore().getAllRoles();
        } else if ("Team".equalsIgnoreCase(type)) {
            members = Application.getUserStore().getAllTeams();
        } else {
            throw new InvalidParameterException("Unknown type of bizz entity : " + type);
        }

        // v3.2 过滤本部门或下级部门
        members = UserFilters.filterMembers32(members, getRequestUser(request));
        members = UserHelper.sortMembers(members);

        // 部门树（仅用于 UserSelector 部门页签浏览）
        if ("Department".equalsIgnoreCase(type) && StringUtils.isBlank(query) && getBoolParameter(request, "tree")) {
            return buildDeptTree(members);
        }

        JSONArray found = new JSONArray();

        if ("User".equals(type)) {
            final ID user = getRequestUser(request);
            // @所有人
            if (StringUtils.isBlank(query) && getBoolParameter(request, "atall")) {
                if (Application.getPrivilegesManager().allow(user, AllowAtAllUsers)) {
                    found.add(JSONUtils.toJSONObject(
                            new String[]{"id", "text"}, new Object[]{USER_ALLS, Language.L("所有人")}));
                }
            }
            // @Rex
            if (getBoolParameter(request, "aibot")
                    && (Application.getPrivilegesManager().allow(user, AllowUseAiBot) || !License.isCommercial())) {
                boolean matched = StringUtils.isBlank(query)
                        || StringUtils.containsIgnoreCase("Rex", query)
                        || StringUtils.containsIgnoreCase(QuickCodeReindexTask.generateQuickCode("Rex"), query);
                if (matched) {
                    found.add(JSONUtils.toJSONObject(
                            new String[]{"id", "text"}, new Object[]{AIBOT_USER, "Rex"}));
                }
            }
        }

        for (Member m : members) {
            if (m.isDisabled()) continue;

            String name = m.getName();

            final User ifUser = m instanceof User ? (User) m : null;
            if (ifUser != null) {
                if (!ifUser.isActive()) continue;
                if (UserHelper.isSystemUser(ifUser.getId())) continue;
                name = ifUser.getFullName();
            }

            // be:4.3
            String nameOfPinyin = QuickCodeReindexTask.generateQuickCode(name);

            if (StringUtils.isBlank(query)
                    || StringUtils.containsIgnoreCase(name, query)
                    || StringUtils.containsIgnoreCase(nameOfPinyin, query)
                    || (ifUser != null && StringUtils.containsIgnoreCase(ifUser.getName(), query))
                    || (ifUser != null && ifUser.getEmail() != null && StringUtils.containsIgnoreCase(ifUser.getEmail(), query))) {

                JSONObject item = JSONUtils.toJSONObject(
                        new String[]{"id", "text"}, new Object[]{m.getIdentity(), name});
                if (ifUser != null && ifUser.getOwningDept() != null) {
                    item.put("subtext", ifUser.getOwningDept().getName());
                }

                found.add(item);

                // 最多显示40个
                if (found.size() >= 40) break;
            }
        }

        return found;
    }

    /**
     * 部门树
     *
     * @param members 已过滤并排序的部门
     * @return
     */
    private JSONArray buildDeptTree(Member[] members) {
        Set<ID> allowed = new HashSet<>();
        for (Member m : members) {
            if (m instanceof Department && !m.isDisabled()) {
                allowed.add((ID) m.getIdentity());
            }
        }

        Map<ID, List<Department>> childMap = new HashMap<>();
        List<Department> roots = new ArrayList<>();
        for (Member m : members) {
            if (!(m instanceof Department) || m.isDisabled()) continue;

            Department dept = (Department) m;
            ID parent = nearestAllowedParent(dept, allowed);
            if (parent == null) {
                roots.add(dept);
            } else {
                childMap.computeIfAbsent(parent, k -> new ArrayList<>()).add(dept);
            }
        }

        JSONArray tree = new JSONArray();
        for (Department root : roots) {
            tree.add(toDeptNode(root, childMap));
        }
        return tree;
    }

    /**
     * 最近的可见父部门
     *
     * @param dept
     * @param allowed
     * @return
     */
    private ID nearestAllowedParent(Department dept, Set<ID> allowed) {
        BusinessUnit parent = dept.getParent();
        while (parent != null) {
            ID parentId = (ID) parent.getIdentity();
            if (allowed.contains(parentId)) return parentId;
            parent = parent.getParent();
        }
        return null;
    }

    /**
     * 部门树节点
     *
     * @param dept
     * @param childMap
     * @return
     */
    private JSONObject toDeptNode(Department dept, Map<ID, List<Department>> childMap) {
        JSONObject node = JSONUtils.toJSONObject(
                new String[]{"id", "text"}, new Object[]{dept.getIdentity(), dept.getName()});

        List<Department> children = childMap.get((ID) dept.getIdentity());
        if (children != null && !children.isEmpty()) {
            JSONArray childrenJson = new JSONArray();
            for (Department child : children) {
                childrenJson.add(toDeptNode(child, childMap));
            }
            node.put("children", childrenJson);
        }
        return node;
    }

    /**
     * 获取符合 UserSelector 组件的数据
     *
     * @param request
     * @param useEntity
     * @return
     * @see UserHelper#parseUsers(JSONArray, ID)
     */
    @PostMapping("user-selector")
    public JSON parseUserSelectorRaw(HttpServletRequest request, @EntityParam(required = false) Entity useEntity) {
        final JSON users = ServletUtils.getRequestJson(request);

        List<String[]> shows = new ArrayList<>();
        for (Object item : (JSONArray) users) {
            String idOrField = (String) item;
            if (ID.isId(idOrField)) {
                String name = UserHelper.getName(ID.valueOf(idOrField));
                if (name != null) {
                    shows.add(new String[]{idOrField, name});
                }

            } else if (useEntity != null && MetadataHelper.getLastJoinField(useEntity, idOrField, true) != null) {
                String fieldLabel = EasyMetaFactory.getLabel(useEntity, idOrField);
                shows.add(new String[]{idOrField, fieldLabel});
            }
        }

        return JSONUtils.toJSONObjectArray(
                new String[]{"id", "text"}, shows.toArray(new String[0][]));
    }
}
