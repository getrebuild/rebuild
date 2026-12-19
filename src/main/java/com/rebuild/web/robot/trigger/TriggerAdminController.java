/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.robot.trigger;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.rebuild.api.RespBody;
import com.rebuild.core.Application;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.MetadataSorter;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.service.trigger.ActionFactory;
import com.rebuild.core.service.trigger.ActionType;
import com.rebuild.core.service.trigger.TriggerAction;
import com.rebuild.core.support.CommonsLog;
import com.rebuild.core.support.License;
import com.rebuild.core.support.i18n.I18nUtils;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.web.BaseController;
import com.rebuild.web.IdParam;
import com.rebuild.web.admin.ConfigCommons;
import org.apache.commons.lang.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.rebuild.core.service.trigger.TriggerHelper.tryParseTargetEntity;

/**
 * @author devezhao
 * @since 2019/05/23
 */
@RestController
@RequestMapping("/admin/robot/")
public class TriggerAdminController extends BaseController {

    @GetMapping("triggers")
    public ModelAndView pageList() {
        return createModelAndView("/admin/robot/trigger-list");
    }

    @GetMapping("trigger/{id}")
    public ModelAndView pageEditor(@PathVariable String id,
                                   HttpServletResponse response) throws IOException {
        ID configId = ID.valueOf(id);
        Object[] config = Application.createQuery(
                "select belongEntity,actionType,when,whenFilter,actionContent,priority,name,whenTimer,isDisabled from RobotTriggerConfig where configId = ?")
                .setParameter(1, configId)
                .unique();
        if (config == null) {
            response.sendError(404);
            return null;
        }

        Entity sourceEntity = MetadataHelper.getEntity((String) config[0]);
        ActionType actionType = ActionType.valueOf((String) config[1]);
        if (!License.isRbvAttached() && actionType.getActionClass().contains(".rbv.")) {
            response.sendError(404,
                    Language.L("免费版不支持此功能 [(查看详情)](https://getrebuild.com/docs/rbv-features)"));
            return null;
        }

        ModelAndView mv = createModelAndView("/admin/robot/trigger-design");
        mv.getModel().put("configId", configId);
        mv.getModel().put("sourceEntity", sourceEntity.getName());
        mv.getModel().put("sourceEntityLabel", EasyMetaFactory.getLabel(sourceEntity));
        mv.getModel().put("sourceEntityIsDetail", sourceEntity.getMainEntity() != null);
        mv.getModel().put("actionType", actionType.name());
        mv.getModel().put("actionTypeLabel", Language.L(actionType));
        mv.getModel().put("when", config[2]);
        mv.getModel().put("whenTimer", config[7] == null ? StringUtils.EMPTY : config[7]);
        mv.getModel().put("whenFilter", JSONUtils.toSafeJson(config[3]));
        mv.getModel().put("actionContent", JSONUtils.toSafeJson(config[4]));
        mv.getModel().put("priority", config[5]);
        mv.getModel().put("name", config[6]);
        mv.getModel().put("isDisabled", config[8] == null ? false : config[8]);

        return mv;
    }

    @GetMapping("trigger/available-actions")
    public RespBody getAvailableActions() {
        List<String[]> alist = new ArrayList<>();
        for (ActionType t : ActionFactory.getAvailableActions()) {
            if (t == ActionType.AIPROCESS) continue;
            alist.add(new String[]{t.name(), Language.L(t)});
        }
        return RespBody.ok(alist);
    }

    @GetMapping("trigger/available-entities")
    public RespBody getAvailableEntities(HttpServletRequest request) {
        String actionType = getParameterNotNull(request, "action");
        TriggerAction action = ActionFactory.createAction(actionType);

        List<String[]> alist = new ArrayList<>();
        for (Entity e : MetadataSorter.sortEntities(null, false, true)) {
            if (action.isUsableSourceEntity(e.getEntityCode())) {
                alist.add(new String[]{e.getName(), EasyMetaFactory.getLabel(e)});
            }
        }
        return RespBody.ok(alist);
    }

    @GetMapping("trigger/list")
    public RespBody triggerList(HttpServletRequest request) {
        String belongEntity = getParameter(request, "entity");
        String q = getParameter(request, "q");
        String action = getParameter(request, "action");
        String sql = "select configId,belongEntity,belongEntity,name,isDisabled,modifiedOn,when,actionType,priority,actionContent,createdOn from RobotTriggerConfig" +
                " where (1=1) and (2=2) and (3=3)" +
                " order by modifiedOn desc, name";
        if (StringUtils.isNotBlank(action)) {
            sql = sql.replace("(3=3)", "actionType = '" + CommonsUtils.escapeSql(action) + "'");
        } else {
            sql = sql.replace("(3=3)", "actionType <> 'AIPROCESS'");
        }

        Object[][] array = ConfigCommons.queryListOfConfig(sql, belongEntity, q);
        for (Object[] o : array) {
            o[7] = Language.L(ActionType.valueOf((String) o[7]));
            // 目标实体
            o[9] = tryParseTargetEntity((String) o[9], (String) o[1]);
        }
        return RespBody.ok(array);
    }

    @GetMapping("trigger/last-logs")
    public RespBody triggerLogs(@IdParam ID triggerId) {
        long s = System.currentTimeMillis();
        Object[][] array = Application.createQueryNoFilter(
                "select logTime,logContent from CommonsLog where type = ? and source = ? and logTime > ? order by logTime desc")
                .setParameter(1, CommonsLog.TYPE_TRIGGER)
                .setParameter(2, triggerId)
                .setParameter(3, CalendarUtils.addDay(-7))
                .setLimit(100)
                .setTimeout(60)
                .array();

        Object[] count = new Object[]{0};
        if (array.length > 0 && (System.currentTimeMillis() - s < 3000)) {
            count = Application.createQueryNoFilter(
                    "select count(logId) from CommonsLog where type = ? and source = ? and logTime > ?")
                    .setParameter(1, CommonsLog.TYPE_TRIGGER)
                    .setParameter(2, triggerId)
                    .setParameter(3, CalendarUtils.addDay(-30))
                    .setTimeout(60)
                    .unique();
        }

        JSON res = JSONUtils.toJSONObject(new String[]{"logs", "count"}, new Object[]{array, count[0]});
        return RespBody.ok(res);
    }

    @GetMapping("trigger/last-run-times")
    public RespBody getLastRunTimes(HttpServletRequest request) {
        String ids = getParameterNotNull(request, "id");

        Map<String, String> times = new HashMap<>();
        for (String id : ids.split("[,;]")) {
            if (!ID.isId(id)) continue;
            Object[] max = Application.createQueryNoFilter(
                    "select max(logTime) from CommonsLog where type = ? and source = ?")
                    .setParameter(1, CommonsLog.TYPE_TRIGGER)
                    .setParameter(2, ID.valueOf(id))
                    .setTimeout(10)
                    .unique();
            if (max != null && max[0] != null) {
                times.put(id, I18nUtils.formatDate((Date) max[0]));
            }
        }
        return RespBody.ok(times);
    }
}
