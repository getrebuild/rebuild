/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.commons;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.RespBody;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.PubShareKey;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.service.dashboard.ChartManager;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.CommandArgs;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.DataDesensitized;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.ShortUrls;
import com.rebuild.core.support.general.FieldValueHelper;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.LocationUtils;
import com.rebuild.web.BaseController;
import com.rebuild.web.IdParam;
import com.rebuild.web.WebConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.WebUtils;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 文件共享
 *
 * @author ZHAO
 * @since 2019/9/26
 */
@Slf4j
@RestController
public class FileShareController extends BaseController {

    // URL for public
    @GetMapping("/filex/make-url")
    public JSON makeUrl(HttpServletRequest request) {
        String fileUrl = getParameterNotNull(request, "url");
        String fromHost = CommonsUtils.getHost(request.getHeader("referer"));
        return JSONUtils.toJSONObject("publicUrl", makePublicUrl(fileUrl, fromHost));
    }

    // URL for share
    @GetMapping("/filex/make-share")
    public JSON makeShareFile(HttpServletRequest request) {
        Assert.isTrue(
                RebuildConfiguration.getBool(ConfigurationItem.FileSharable),
                Language.L("系统不允许分享"));

        String fileUrl = getParameterNotNull(request, "url");
        int time = getIntParameter(request, "time", 5);
        String shareKey = ShortUrls.make(fileUrl, time * 60, getRequestUser(request));

        String shareUrl = RebuildConfiguration.getHomeUrl("s/" + shareKey);
        return JSONUtils.toJSONObject("shareUrl", shareUrl);
    }

    @GetMapping("/s/{shareKey}")
    public ModelAndView viewSharedFile(@PathVariable String shareKey,
                                       HttpServletRequest request,
                                       HttpServletResponse response) throws IOException {
        if (!RebuildConfiguration.getBool(ConfigurationItem.FileSharable)) {
            response.sendError(403, Language.L("系统不允许分享"));
            return null;
        }

        // 先返回极简初始页
        Cookie viewCookie = WebUtils.getCookie(request, "rb_share_loading");
        if (viewCookie == null && !"1".equals(getParameter(request, "v"))) {
            return createModelAndView("/common/loading-index");
        }

        String fileUrl = ShortUrls.retrieveUrl(shareKey);
        // 公开会话分享（无状态，不落库）
        boolean pubShare = false;
        if (fileUrl == null) {
            ID pubShareChatId = PubShareKey.parse(shareKey);
            if (pubShareChatId == null || pubShareChatId.getEntityCode() != EntityHelper.AibotChat) {
                response.sendError(403, Language.L("分享已过期"));
                return null;
            }
            fileUrl = pubShareChatId.toString();
            pubShare = true;
        }

        final ID folderOrDashOrChat45 = ID.isId(fileUrl) ? ID.valueOf(fileUrl) : null;

        // 分享人（公开分享页仅展示脱敏姓名）
        Object[] sharer = Application.createQueryNoFilter(
                "select createdBy from ShortUrl where shortKey = ?")
                .setParameter(1, shareKey)
                .unique();
        ID shareBy = sharer == null ? null : (ID) sharer[0];
        if (!pubShare && (shareBy == null || !UserHelper.isActive(shareBy))) {
            response.sendError(403, Language.L("分享已过期"));
            return null;
        }
        String shareByName = sharer == null ? null : DataDesensitized.any(UserHelper.getName((ID) sharer[0]));

        // v4.5 分享 AI 会话
        if (folderOrDashOrChat45 != null && folderOrDashOrChat45.getEntityCode() == EntityHelper.AibotChat) {
            Object[] chat = Application.createQueryNoFilter(
                    "select subject,contents,createdBy from AibotChat where chatId = ?")
                    .setParameter(1, folderOrDashOrChat45)
                    .unique();
            if (chat == null) {
                response.sendError(403, Language.L("分享不存在"));
                return null;
            }
            JSONArray contents = JSON.parseArray((String) chat[1]);
            if (contents == null || contents.isEmpty()) {
                response.sendError(403, Language.L("分享不存在"));
                return null;
            }

            // 仅保留问答消息，忽略思考过程等
            JSONArray msgs = new JSONArray();
            for (int i = 0; i < contents.size(); i++) {
                JSONObject msg = contents.getJSONObject(i);
                String role = msg.getString("role");
                if (!("user".equals(role) || "assistant".equals(role) || "ai".equals(role))) continue;

                JSONObject m = JSONUtils.toJSONObject(
                        new String[]{"role", "content"},
                        new Object[]{role, msg.getString("content")});

                if ("user".equals(role)) {
                    JSONArray attachNames = new JSONArray();
                    JSONArray attachs = msg.getJSONArray("attach");
                    if (CollectionUtils.isNotEmpty(attachs)) {
                        try {
                            for (int j = 0; j < attachs.size(); j++) {
                                JSONObject a = attachs.getJSONObject(j);
                                if (a.containsKey("file")) {
                                    attachNames.add(Language.L("[文件] %s", QiniuCloud.parseFileName(a.getString("file"))));
                                } else if (a.containsKey("record") && ID.isId(a.getString("record"))) {
                                    attachNames.add(Language.L("[记录] %s", FieldValueHelper.getLabelNotry(ID.valueOf(a.getString("record")))));
                                } else if (a.containsKey("listFilter")) {
                                    String entity = a.getJSONObject("listFilter").getString("entity");
                                    attachNames.add(Language.L("[列表] %s", EasyMetaFactory.getLabel(MetadataHelper.getEntity(entity))));
                                }
                            }
                        } catch (Exception ex) {
                            log.error(ex.getMessage(), ex);
                        }
                    }

                    if (StringUtils.isNotBlank(msg.getString("skill"))) attachNames.add(msg.getString("skill"));
                    if (!attachNames.isEmpty()) m.put("attach", attachNames);
                }

                // 空内容（如仅附件或技能触发）且无附件标签时跳过
                if (StringUtils.isBlank(msg.getString("content")) && m.getString("attach") == null) continue;
                msgs.add(m);
            }

            Map<String, Object> map = new HashMap<>();
            map.put("chatName", chat[0]);
            map.put("messages", JSONUtils.toSafeJson(msgs));
            map.put("pageFooter", "由 Rex AI 提供支持");
            map.put("shareByName", shareByName);
            return createModelAndView("/common/shared-chat", map);
        }

        // 分享仪表盘
        if (folderOrDashOrChat45 != null && folderOrDashOrChat45.getEntityCode() == EntityHelper.DashboardConfig) {
            String dashName = FieldValueHelper.getLabelNotry(folderOrDashOrChat45);
            if (Objects.equals(dashName, FieldValueHelper.MISS_REF_PLACE)) {
                response.sendError(403, Language.L("分享不存在"));
                return null;
            }

            Object[] o = Application.getQueryFactory().uniqueNoFilter(folderOrDashOrChat45, "config");
            JSONArray dashConfig = JSON.parseArray(o[0].toString());
            // 使用分享人的数据权限
            ChartManager.instance.richingCharts(dashConfig, shareBy);

            Map<String, Object> map = new HashMap<>();
            map.put("dashName", dashName);
            map.put("dashId", folderOrDashOrChat45);
            map.put("dashConfig", JSONUtils.toSafeJson(dashConfig));
            map.put("shareKey", shareKey);
            map.put("shareByName", shareByName);
            map.put(WebConstants.CSRF_TOKEN, "sk:" + shareKey);
            return createModelAndView("/common/shared-dash", map);
        }

        // 分享目录
        if (folderOrDashOrChat45 != null && folderOrDashOrChat45.getEntityCode() == EntityHelper.AttachmentFolder) {
            String viewFile = getParameter(request, "file");
            // 查看目录内文件
            if (ID.isId(viewFile)) {
                fileUrl = (String) QueryHelper.queryFieldValue(ID.valueOf(viewFile), "filePath");
            } else {
                String folderName = FieldValueHelper.getLabelNotry(folderOrDashOrChat45);
                if (Objects.equals(folderName, FieldValueHelper.MISS_REF_PLACE)) {
                    response.sendError(403, Language.L("分享不存在"));
                    return null;
                }

                Map<String, Object> map = new HashMap<>();
                map.put("folderName", folderName);
                map.put("shareByName", shareByName);

                Object[][] array = Application.createQueryNoFilter(
                        "select attachmentId,fileName,fileSize,fileType,modifiedOn from Attachment where inFolder = ? and isDeleted <> 'T' order by fileName")
                        .setParameter(1, folderOrDashOrChat45)
                        .array();
                List<String[]> files = new ArrayList<>();
                DateFormat df = new SimpleDateFormat("yyyy/MM/dd HH:mm");
                for (Object[] o : array) {
                    files.add(new String[]{
                            shareKey + "?file=" + o[0],
                            (String) o[1],
                            FileUtils.byteCountToDisplaySize(ObjectUtils.toLong(o[2])),
                            (String) o[3],
                            df.format((Date) o[4]),
                    });
                }
                map.put("folderFiles", files);

                return createModelAndView("/common/shared-folder", map);
            }
        }

        // v4.2 检查文件是否存在
        Object[] e = Application.createQueryNoFilter(
                "select attachmentId from Attachment where isDeleted <> 'T' and filePath = ?")
                .setParameter(1, fileUrl).unique();
        if (e == null) {
            response.sendError(403, Language.L("分享的文件不存在"));
            return null;
        }

        // v4.5-b3 指定 attname 则直接下载而非预览
        // 注意 URL 需编码
        String attname = getParameter(request, "attname");
        if (StringUtils.isNotBlank(attname)) {
            String publicUrl = makePublicUrl(fileUrl, null);
            publicUrl += (publicUrl.contains("?") ? "&" : "?") + "attname=" + CodecUtils.urlEncode(attname);
            response.sendRedirect(publicUrl);
            return null;
        }

        Map<String, Object> map = new HashMap<>();
        map.put("publicUrl", makePublicUrl(fileUrl, null));
        map.put("shareByName", shareByName);
        map.put(WebConstants.CSRF_TOKEN, AuthTokenManager.generateCsrfToken(180));
        return createModelAndView("/common/shared-file", map);
    }

    @GetMapping("/filex/all-make-share")
    public RespBody allSharedFiles(HttpServletRequest request) {
        String sql = "select shortKey,longUrl,expireTime,createdOn,createdBy,shortId" +
                " from ShortUrl where (expireTime > ? or expireTime is null) and (1=1) order by createdOn desc";

        // 管理员可见全部
        final ID user = getRequestUser(request);
        if (!UserHelper.isAdmin(user)) {
            sql = sql.replace("(1=1)", "createdBy = '" + user + "'");
        }

        Object[][] array = Application.createQueryNoFilter(sql)
                .setParameter(1, CalendarUtils.now())
                .setLimit(2000)
                .array();
        for (Object[] o : array) {
            o[0] = RebuildConfiguration.getHomeUrl("s/" + o[0]);
            o[4] = UserHelper.getName((ID) o[4]);

            final ID folderOrDashOrChat45 = ID.isId(o[1]) ? ID.valueOf((String) o[1]) : null;
            if (folderOrDashOrChat45 != null) {
                if (folderOrDashOrChat45.getEntityCode() == EntityHelper.AibotChat) {
                    o[1] = o[1] + "/" + Language.L("AI 会话分享");
                } else if (folderOrDashOrChat45.getEntityCode() == EntityHelper.AttachmentFolder
                        || folderOrDashOrChat45.getEntityCode() == EntityHelper.DashboardConfig) {
                    o[1] = o[1] + "/" + FieldValueHelper.getLabel(folderOrDashOrChat45);
                }
            }
        }

        return RespBody.ok(array);
    }

    @PostMapping("/filex/del-make-share")
    public RespBody delSharedFile(@IdParam ID shortId) {
        Application.getCommonsService().delete(shortId, false);
        return RespBody.ok();
    }

    @GetMapping("/filex/is-make-share")
    public RespBody isSharedFile(HttpServletRequest request) {
        final String longUrl = getParameterNotNull(request, "longUrl");
        final ID user = getRequestUser(request);

        // 当前用户对该对象的已有有效分享（含永久），取最新一条
        Object[][] has = Application.createQueryNoFilter(
                "select shortKey from ShortUrl " +
                        "where longUrl = ? and createdBy = ? and (expireTime > ? or expireTime is null) order by createdOn desc")
                .setParameter(1, longUrl)
                .setParameter(2, user)
                .setParameter(3, CalendarUtils.now())
                .setLimit(1)
                .array();
        if (has.length == 0) return RespBody.ok(null);

        return RespBody.ok(RebuildConfiguration.getHomeUrl("s/" + has[0][0]));
    }

    /**
     * @param fileUrl
     * @param checkIfLocal
     * @return
     */
    public static String makePublicUrl(String fileUrl, String checkIfLocal) {
        String publicUrl;
        if (QiniuCloud.instance().available()) {
            publicUrl = QiniuCloud.instance().makeUrl(fileUrl, 15 * 60);
        } else {
            String e = CodecUtils.randomCode(40);
            Application.getCommonsCache().put(e, "rb", 5 * 60);

            publicUrl = "filex/access/" + fileUrl + "?e=" + e;
            publicUrl = RebuildConfiguration.getHomeUrl(publicUrl);

            if (checkIfLocal != null && LocationUtils.isPrivate(checkIfLocal)) {
                String localUrl = CommandArgs.getString(CommandArgs._HomeURLLocal);
                if (localUrl != null) {
                    publicUrl = publicUrl.replace(RebuildConfiguration.getHomeUrl(), localUrl);
                }
            }
        }
        return publicUrl;
    }
}
