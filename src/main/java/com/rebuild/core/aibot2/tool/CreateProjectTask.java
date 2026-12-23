/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.service.project.ProjectManager;
import com.rebuild.core.service.project.ProjectPlanConfigService;
import com.rebuild.core.service.project.ProjectTaskService;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/7/24
 */
@Slf4j
public class CreateProjectTask implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    private static final String[] PRIORITY_NAMES = new String[]{"较低", "普通", "紧急", "非常紧急"};

    private static class Prepared {
        Record record;
        ConfigBean projectConfig;
        ConfigBean projectPlanConfig;
        String executorName;
    }

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);
        Prepared p = prepare(args);

        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("操作", "新建任务");
            changes.put("项目", p.projectConfig.getString("projectName"));
            changes.put("任务面板", p.projectPlanConfig.getString("planName"));
            changes.put("任务标题", p.record.getString("taskName"));
            if (p.executorName != null) {
                changes.put("执行人", p.executorName);
            }
            Integer priority = p.record.getInt("priority");
            changes.put("优先级", priority == null ? PRIORITY_NAMES[1] + "（默认）" : PRIORITY_NAMES[priority]);
            if (StringUtils.isNotBlank(args.getString("deadline"))) {
                changes.put("截止时间", args.getString("deadline"));
            }
            String description = p.record.getString("description");
            if (StringUtils.isNotBlank(description)) {
                changes.put("任务描述", description);
            }
            if (p.record.hasValue("attachments", false)) {
                changes.put("附件", "已附带");
            }
            return ConfirmSupport.pendingResult(changes);
        }

        return create(p);
    }

    /**
     * 创建项目任务并返回结果，供开放接口直接调用（不走二次确认）
     *
     * @param args
     * @return
     */
    public static JSONObject create(JSONObject args) {
        return create(prepare(args));
    }

    private static JSONObject create(Prepared p) {
        Record record = Application.getBean(ProjectTaskService.class).create(p.record);

        Object[] taskNumber = Application.getQueryFactory().uniqueNoFilter(record.getPrimary(), "taskNumber");
        String projectCode = p.projectConfig.getString("projectCode");
        String taskNo = String.format("%s-%s", projectCode, taskNumber != null ? taskNumber[0] : "?");

        String url = AppUtils.getContextPath("/app/redirect?id=" + record.getPrimary());
        return JSONUtils.toJSONObject(
                new String[]{"status", "id", "taskNumber", "url", "message"},
                new Object[]{"ok", record.getPrimary().toLiteral(), taskNo, url,
                        String.format("已成功创建任务 [%s]，编号: %s，项目: %s%s，[点击查看](%s)，请将此链接展示给用户",
                                record.getString("taskName"), taskNo, p.projectConfig.getString("projectName"),
                                p.executorName == null ? "" : "，执行人: " + p.executorName, url)});
    }

    /**
     * 校验参数并构建待创建记录
     *
     * @param args
     * @return
     */
    private static Prepared prepare(JSONObject args) {
        String taskName = args.getString("taskName");
        if (StringUtils.isBlank(taskName)) {
            throw new KnownToolException("任务标题 (taskName) 不能为空");
        }

        String project = args.getString("project");
        if (StringUtils.isBlank(project)) {
            throw new KnownToolException("项目 (project) 不能为空，请提供项目名称或ID");
        }

        final ID user = UserContextHolder.getUser();

        ConfigBean projectConfig = resolveProject(project, user);
        ID projectId = projectConfig.getID("id");

        Set<ID> members = projectConfig.get("members", Set.class);
        if (!members.contains(user)) {
            throw new KnownToolException("你不是项目 [" + projectConfig.getString("projectName") + "] 的成员，无法创建任务");
        }

        ConfigBean projectPlanConfig = resolveProjectPlan(args.getString("projectPlan"), projectId);
        ID projectPlanId = projectPlanConfig.getID("id");

        Record record = EntityHelper.forNew(EntityHelper.ProjectTask, user);
        record.setID("projectId", projectId);
        record.setID("projectPlanId", projectPlanId);
        record.setString("taskName", taskName);

        Integer priority = args.getInteger("priority");
        if (priority != null) {
            if (priority < 0 || priority > 3) {
                throw new KnownToolException("无效的优先级 (priority) : " + priority + "，可用值: 0=较低, 1=普通, 2=紧急, 3=非常紧急");
            }
            record.setInt("priority", priority);
        }

        String deadline = args.getString("deadline");
        if (StringUtils.isNotBlank(deadline)) {
            Date deadlineDate = CommonsUtils.parseDate(deadline);
            if (deadlineDate == null) {
                throw new KnownToolException("无法解析截止时间: " + deadline + "，请使用 yyyy-MM-dd HH:mm:ss 格式");
            }
            record.setDate("deadline", deadlineDate);
        }

        String description = args.getString("description");
        if (StringUtils.isNotBlank(description)) {
            record.setString("description", description);
        }

        String executorName = null;
        String executor = args.getString("executor");
        if (StringUtils.isNotBlank(executor)) {
            ID executorId = ToolHelper.resolveUser(executor);
            // 解析失败不能静默跳过，否则任务已创建但无执行人，而成功消息会让模型告知用户「已指派」
            if (executorId == null) {
                throw new KnownToolException("未找到执行人 : " + executor + "，请提供用户 ID 或用户全名");
            }
            if (!members.contains(executorId)) {
                throw new KnownToolException("执行人 " + executor + " 不是项目 ["
                        + projectConfig.getString("projectName") + "] 的成员");
            }
            record.setID("executor", executorId);
            executorName = Application.getUserStore().getUser(executorId).getFullName();
        }

        // 附件（支持单个 fileKey 字符串或数组）
        String attachmentsStr = ToolHelper.resolveFileKeys(args.get("attachments"));
        if (attachmentsStr != null) {
            record.setString("attachments", attachmentsStr);
        }

        Prepared p = new Prepared();
        p.record = record;
        p.projectConfig = projectConfig;
        p.projectPlanConfig = projectPlanConfig;
        p.executorName = executorName;
        return p;
    }

    /**
     * 解析项目（支持 ID 或名称模糊匹配）
     */
    private static ConfigBean resolveProject(String projectIdent, ID user) {
        if (ID.isId(projectIdent)) {
            return ProjectManager.instance.getProject(ID.valueOf(projectIdent), user);
        }

        ConfigBean[] available = ProjectManager.instance.getAvailable(user);
        List<ConfigBean> matched = new ArrayList<>();
        for (ConfigBean p : available) {
            if (p.getInteger("status") == ProjectManager.STATUS_ARCHIVED) continue;
            String name = p.getString("projectName");
            if (name.equalsIgnoreCase(projectIdent)) return p;
            if (name.contains(projectIdent)) matched.add(p);
        }

        if (matched.isEmpty()) {
            throw new KnownToolException("未找到匹配的项目: " + projectIdent);
        }
        if (matched.size() == 1) {
            return matched.get(0);
        }

        JSONArray list = new JSONArray();
        for (ConfigBean p : matched) {
            list.add(JSONUtils.toJSONObject(
                    new String[]{"id", "name"},
                    new Object[]{p.getID("id").toLiteral(), p.getString("projectName")}));
        }
        throw new KnownToolException("匹配到多个项目，请指定更精确的名称或ID: " + list.toJSONString());
    }

    /**
     * 解析任务面板（支持 ID 或名称匹配，不传则使用第一个可新建的面板）
     */
    private static ConfigBean resolveProjectPlan(String planIdent, ID projectId) {
        ConfigBean[] plans = ProjectManager.instance.getPlansOfProject(projectId);

        if (StringUtils.isBlank(planIdent)) {
            for (ConfigBean plan : plans) {
                if (plan.getInteger("flowStatus") == ProjectPlanConfigService.FLOW_STATUS_START) {
                    return plan;
                }
            }
            throw new KnownToolException("该项目下没有可新建任务的面板");
        }

        if (ID.isId(planIdent)) {
            // 不校验归属会把任务挂到其他项目的面板上
            ID planId = ID.valueOf(planIdent);
            for (ConfigBean plan : plans) {
                if (plan.getID("id").equals(planId)) {
                    return plan;
                }
            }
            throw new KnownToolException("任务面板不属于该项目 : " + planIdent);
        }

        for (ConfigBean plan : plans) {
            if (plan.getString("planName").equalsIgnoreCase(planIdent)
                    || plan.getString("planName").contains(planIdent)) {
                return plan;
            }
        }

        throw new KnownToolException("未找到匹配的任务面板: " + planIdent);
    }
}
