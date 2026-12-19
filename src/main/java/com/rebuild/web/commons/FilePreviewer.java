/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.commons;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.RespBody;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.files.FilesHelper;
import com.rebuild.core.support.OnlyOffice;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.general.RecordBuilder;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.ExcelUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.OkHttpUtils;
import com.rebuild.utils.RbAssert;
import com.rebuild.web.BaseController;
import com.rebuild.web.InvalidParameterException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static com.rebuild.core.support.ConfigurationItem.AppName;
import static com.rebuild.core.support.ConfigurationItem.OnlyofficeServer;
import static com.rebuild.web.commons.FileShareController.makePublicUrl;

/**
 * 文档预览
 *
 * @author devezhao
 * @see FileDownloader
 * @since 04/07/2025
 */
@Slf4j
@RestController
public class FilePreviewer extends BaseController {

    @GetMapping("/commons/file-view")
    public ModelAndView fileView44(HttpServletRequest request) {
        String src = getParameterNotNull(request, "src");

        Map<String, Object> map = new HashMap<>();
        map.put("publicUrl", makePublicUrl(src, null));
        map.put("title", Language.L("查看文件"));
        return createModelAndView("/common/shared-file", map);
    }

    @GetMapping("/commons/file-preview")
    public ModelAndView ooPreview(HttpServletRequest request, HttpServletResponse response) throws IOException {
        return ooPreviewOrEditor(request, response, false);
    }

    @GetMapping({"/commons/file-editor", "/filex/editor"})
    public ModelAndView ooEditor(HttpServletRequest request, HttpServletResponse response) throws IOException {
        getRequestUser(request);  // check

        String src = getParameterNotNull(request, "src");
        if (ID.isId(src)) {
            ID id = ID.valueOf(src);
            if (id.getEntityCode() == EntityHelper.Attachment) {
                RbAssert.is(FilesHelper.isFileEditable(getRequestUser(request), id),
                        Language.L("无权修改此文件"));
            }
            src = getFileById(id, getRequestUser(request));
        }

        if (src.endsWith(".md")) {
            return mdEditor(request);
        }
        if (OnlyOffice.isUseOoPreview()) {
            return ooPreviewOrEditor(request, response, true);
        }
        return ErrorPageView.createErrorPage(Language.L("请配置 ONLYOFFICE 后使用"));
    }

    /**
     * 编辑 MD 文件
     *
     * @param request
     * @return
     * @throws IOException
     * @see #mdEditorSaveCallback(HttpServletRequest)
     */
    private ModelAndView mdEditor(HttpServletRequest request) throws IOException {
        String src = getParameterNotNull(request, "src");
        ID id = null;
        if (ID.isId(src)) {
            id = ID.valueOf(src);
            src = getFileById(id, getRequestUser(request));
        }
        RbAssert.is(id == null || FilesHelper.isFileEditable(getRequestUser(request), id),
                Language.L("无权修改此文件"));

        File file = QiniuCloud.downloadFile(src);
        String content = FileUtils.readFileToString(file, StandardCharsets.UTF_8);

        ModelAndView mv = createModelAndView("/common/md-preview");
        mv.getModel().put("content", content);
        mv.getModel().put("fileid", id);
        mv.getModel().put("title", QiniuCloud.parseFileName(file.getName()) + " - " + Language.L("文档编辑"));
        return mv;
    }

    // 预览或编辑 Office 文件
    private ModelAndView ooPreviewOrEditor(HttpServletRequest request, HttpServletResponse response, boolean editor) throws IOException {
        String src = getParameterNotNull(request, "src");
        ID id = null;
        if (ID.isId(src)) {
            id = ID.valueOf(src);
            src = getFileById(id, getRequestUser(request));
        }

        // v4.0 兼容
        if (!OnlyOffice.isUseOoPreview()) {
            String previewUrl = OnlyOffice.getBestPreviewUrl();
            previewUrl += CodecUtils.urlEncode(getFileFullUrl(src, AppUtils.getRequestUser(request)));
            response.sendRedirect(previewUrl);
            return null;
        }

        // https://api.onlyoffice.com/docs/docs-api/usage-api/config/
        JSONObject editorConfig = JSONUtils.toJSONObject(
                new String[]{"mode", "lang", "toolbar", "menu"},
                new Object[]{"view", AppUtils.getReuqestLocale(request), false, false});
        String[] user = new String[]{"REBUILD", "REBUILD"};
        ID userid = AppUtils.getRequestUser(request);
        if (userid != null) {
            user = new String[]{userid.toString(), UserHelper.getName(userid)};
        }
        editorConfig.put("user", JSONUtils.toJSONObject(new String[]{"id", "name"}, user));

        JSONObject customization = new JSONObject();
        customization.put("uiTheme", "theme-dark");
        customization.put("about", false);
        customization.put("logo", JSONUtils.toJSONObject("visible", false));

        // 编辑模式
        if (editor) {
            String callbackUrl = RebuildConfiguration.getHomeUrl("/commons/file-editor-save");
            String fileKey = src.split("\\?")[0];
            callbackUrl += "?fileKey=" + CodecUtils.urlEncode(fileKey);
            callbackUrl += "&_csrfToken=" + AuthTokenManager.generateCsrfToken(CommonsCache.TS_HOUR * 12);
            if (id != null) callbackUrl += "&id=" + id;

            editorConfig.put("callbackUrl", callbackUrl);
            editorConfig.put("mode", "edit");
            editorConfig.put("toolbar", true);
            editorConfig.put("menu", true);
            customization.put("forcesave", true);
            // v4.2 自动保存
            customization.put("autosave", "1".equals(getParameter(request, "autosave")));
        }
        editorConfig.put("customization", customization);

        Object[] ps = OnlyOffice.buildPreviewParams(src, editorConfig);

        JSONObject ooConfig = new JSONObject();
        ooConfig.put("document", ps[0]);
        ooConfig.put("token", ps[1]);
        ooConfig.put("editorConfig", editorConfig);

        ModelAndView mv = createModelAndView("/common/oo-preview");
        mv.getModel().put(OnlyofficeServer.name(), OnlyOffice.getOoServer());

        String fileName = ((JSONObject) ps[0]).getString("title");

        // 编辑模式
        if (editor) {
            ooConfig.put("type", "desktop");
            mv.getModel().put("title", fileName + " - " + Language.L("文档编辑") + " · " + RebuildConfiguration.get(AppName));
        } else {
            // https://api.onlyoffice.com/docs/docs-api/usage-api/config/#type
            String view = StringUtils.defaultIfBlank(getParameter(request, "view"), "embedded");
            ooConfig.put("type", view);
            mv.getModel().put("title", fileName + " - " + Language.L("文档预览"));
        }
        if (CommonsUtils.DEVLOG) System.out.println("[dev] " + JSONUtils.prettyPrint(ooConfig));
        mv.getModel().put("_DocEditorConfig", JSONUtils.toSafeJson(ooConfig));
        return mv;
    }

    // https://api.onlyoffice.com/docs/docs-api/usage-api/callback-handler/
    @PostMapping("/commons/file-editor-save")
    public void ooEditorSaveCallback(HttpServletRequest request, HttpServletResponse response) {
        final JSONObject status = (JSONObject) ServletUtils.getRequestJson(request);
        if (CommonsUtils.DEVLOG) System.out.println("[dev] oo-callback : " + request.getQueryString() + "\n" + JSONUtils.prettyPrint(status));

        // saving
        int statusVal = status.getIntValue("status");
        if (statusVal == 2 || statusVal == 6) {
            // 授权检测
            String csrfToken = getParameter(request, "_csrfToken");
            if (AuthTokenManager.verifyToken(csrfToken) == null) {
                ServletUtils.writeJson(response, "{\"error\":\"UNAUTHORIZED ACCESS\"}");
                return;
            }

            String fileKey = getParameter(request, "fileKey");
            boolean data41 = fileKey.startsWith("/data/");
            if (data41) fileKey = fileKey.substring(6);

            String hasId = getParameter(request, "id");
            if (ID.isId(hasId)) {
                String[] fileKey_s = fileKey.split("/");
                String fileName = QiniuCloud.parseFileName(fileKey);
                fileName = String.format("%s__%s",
                        CalendarUtils.getDateFormat("HHmmssSSS").format(CalendarUtils.now()), fileName);
                fileKey_s[fileKey_s.length - 1] = fileName;
                fileKey = StringUtils.join(fileKey_s, "/");
            }

            File dest;
            if (QiniuCloud.instance().available() && !data41) {
                dest = RebuildConfiguration.getFileOfTemp("oo-tmpfile-" + CommonsUtils.randomHex());
            } else {
                dest = RebuildConfiguration.getFileOfData(fileKey);
            }

            String changedUrl = status.getString("url");
            try {
                boolean s = OkHttpUtils.readBinary(changedUrl, dest, null);
                if (!s) {
                    log.error("Reading file error : {}", fileKey);
                    ServletUtils.writeJson(response, "{\"error\":\"READING FILE ERROR\"}");
                    return;
                }

                // v4.2 修正格式
                String destName = dest.getName().toLowerCase();
                if (destName.endsWith(".xlsx") || destName.endsWith(".xls")) {
                    ExcelUtils.reSaveAndCalcFormula(dest.toPath(), false);
                }

                // v4.3 文件大小
                long fileSize = FileUtils.sizeOf(dest);

                if (QiniuCloud.instance().available() && !data41) {
                    QiniuCloud.instance().upload(dest, fileKey);
                    FileUtils.deleteQuietly(dest);
                }

                saveFileById(fileKey, fileSize, hasId, status.getJSONArray("users"));

            } catch (Exception e) {
                log.error("Saving file error : {}", fileKey, e);
                ServletUtils.writeJson(response, "{\"error\":\"SAVING FILE ERROR\"}");
                return;
            }
        }

        // echo
        ServletUtils.writeJson(response, "{\"error\":0}");
    }

    @PostMapping("/commons/md-editor-save")
    public RespBody mdEditorSaveCallback(HttpServletRequest request) throws IOException {
        final ID user = getRequestUser(request);
        JSONObject data = (JSONObject) ServletUtils.getRequestJson(request);

        ID fileid = ID.valueOf(data.getString("id"));
        String content = data.getString("content");

        if (fileid.getEntityCode() == EntityHelper.DataReportConfig) {
            if (!UserHelper.isAdmin(user)) return RespBody.errorl("无权修改此文件");
        } else if (fileid.getEntityCode() != EntityHelper.Attachment
                || !FilesHelper.isFileEditable(user, fileid)) {
            return RespBody.errorl("无权修改此文件");
        }

        Object[] o = Application.getQueryFactory().uniqueNoFilter(fileid, "filePath");
        if (o == null || o[0] == null) return RespBody.errorl("文件不存在");
        String fileKey = o[0].toString();

        File tmp = RebuildConfiguration.getFileOfTemp("md-tmpfile-" + CommonsUtils.randomHex());
        FileUtils.writeStringToFile(tmp, content, StandardCharsets.UTF_8);
        long fileSize = FileUtils.sizeOf(tmp);

        if (QiniuCloud.instance().available()) {
            QiniuCloud.instance().upload(tmp, fileKey);
            FileUtils.deleteQuietly(tmp);
        } else {
            File dest = RebuildConfiguration.getFileOfData(fileKey);
            FileUtils.deleteQuietly(dest);
            FileUtils.moveFile(tmp, dest);
        }

        saveFileById(fileKey, fileSize, fileid, (JSONArray) JSONArray.toJSON(new String[]{user.toString()}));
        return RespBody.ok();
    }

    /**
     * @param fileKey
     * @param fileSize
     * @param id
     * @param users
     */
    private void saveFileById(String fileKey, long fileSize, Object id, JSONArray users) {
        if (!ID.isId(id)) return;

        ID user = UserService.SYSTEM_USER;
        if (CollectionUtils.isNotEmpty(users)) {
            if (ID.isId(users.getString(0))) {
                user = ID.valueOf(users.getString(0));
            }
        }

        ID fileid = ID.valueOf(id.toString());
        Record record = null;
        if (fileid.getEntityCode() == EntityHelper.DataReportConfig) {
            record = RecordBuilder.builder(fileid)
                    .add("templateFile", fileKey)
                    .build(user);
        } else if (fileid.getEntityCode() == EntityHelper.Attachment) {
            record = RecordBuilder.builder(fileid)
                    .add("filePath", fileKey)
                    .add("fileSize", fileSize)
                    .build(user);
        }
        if (record == null) return;

        ID o = UserContextHolder.setUser(user);
        try {
            Application.getService(fileid.getEntityCode()).update(record);
        } finally {
            UserContextHolder.clearUser(o);
        }
    }

    /**
     * @param id
     * @param user
     * @return
     */
    private String getFileById(ID id, ID user) {
        Object[] e = null;
        // 报表
        if (id.getEntityCode() == EntityHelper.DataReportConfig) {
            RbAssert.is(UserHelper.isAdmin(user), Language.L("无权修改此文件"));
            e = Application.getQueryFactory().uniqueNoFilter(id, "templateFile");
            if (e != null && e[0] != null) e[0] = "/data/" + e[0];
        }
        // 文件
        if (id.getEntityCode() == EntityHelper.Attachment) {
            RbAssert.is(FilesHelper.isFileManageable(user, id), Language.L("无权修改此文件"));
            e = Application.getQueryFactory().uniqueNoFilter(id, "filePath");
        }

        RbAssert.is(e != null && e[0] != null, "FILE NOT FOUND:" + id);
        return (String) e[0];
    }

    /**
     * @param src
     * @return
     */
    protected String getFileFullUrl(final String src, ID user) {
        if (CommonsUtils.isExternalUrl(src)) return src;
        if (user == null) throw new InvalidParameterException(Language.L("无效请求用户"));

        String fileUrl = src;
        boolean temp = fileUrl.startsWith("/temp/");
        boolean data = fileUrl.startsWith("/data/");
        if (temp || data) fileUrl = fileUrl.substring(6);

        fileUrl = String.format("/filex/download/%s?temp=%s&data=%s&_csrfToken=%s",
                fileUrl, temp, data, AuthTokenManager.generateCsrfToken(60 * 5));
        fileUrl = RebuildConfiguration.getHomeUrl(fileUrl);
        return fileUrl;
    }
}
