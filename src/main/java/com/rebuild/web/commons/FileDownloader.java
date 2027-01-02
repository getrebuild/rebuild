/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.commons;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.engine.ID;
import com.qiniu.storage.model.FileInfo;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.files.FilesHelper;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.OkHttpUtils;
import com.rebuild.utils.RbAssert;
import com.rebuild.utils.img.ImageView2;
import com.rebuild.web.BaseController;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.math.NumberUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * 文件下载/查看
 *
 * @author devezhao
 * @since 01/03/2019
 */
@Slf4j
@Controller
@RequestMapping("/filex/")
public class FileDownloader extends BaseController {

    @GetMapping("img/**")
    public void viewImg(HttpServletRequest request, HttpServletResponse response) throws IOException {
        final ID user = checkUser(request);
        RbAssert.isAllow(user != null, "Unauthorized access");

        String filepath = request.getRequestURI();
        filepath = filepath.split("/filex/img/")[1];
        filepath = CodecUtils.urlDecode(filepath);

        // 外链图片不跳转，返回占位图；需要查看时由用户主动点击
        if (CommonsUtils.isExternalUrl(filepath)) {
            if (UrlSafe.isTrusted(filepath)) {
                response.sendRedirect(filepath);
                return;
            }

            response.setContentType("image/png");
            writeStream(CommonsUtils.getStreamOfRes("web/assets/img/image.png"), response);
            return;
        }

        if (!isUnsafeAccess(request) && !FilesHelper.isPathReadable(filepath, user)) {
            response.sendError(HttpStatus.FORBIDDEN.value(), Language.L("你没有查看此文件的权限"));
            return;
        }

        final boolean temp = getBoolParameter(request, "temp");
        final boolean local = temp || getBoolParameter(request, "local");  // 强制本地

        String imageView2 = request.getQueryString();
        if (imageView2 != null && imageView2.contains("imageView2/")) {
            imageView2 = "imageView2/" + imageView2.split("imageView2/")[1].split("&")[0];

            // svg/webp are not supported
            if (filepath.toLowerCase().endsWith(".svg") || filepath.toLowerCase().endsWith(".webp")) {
                imageView2 = null;
            }
        } else {
            imageView2 = null;
        }

        // v3.9 SVG 安全问题
        if (filepath.toLowerCase().endsWith(".svg")) {
            writeStream(CommonsUtils.getStreamOfRes("web/assets/img/image.png"), response);
            return;
        }

        final int cacheTime = 60;
        ServletUtils.addCacheHead(response, cacheTime);

        // Local storage || temp || local
        if (!QiniuCloud.instance().available() || local) {
            String fileName = QiniuCloud.parseFileName(filepath);
            String mimeType = request.getServletContext().getMimeType(fileName);
            if (mimeType != null) {
                response.setContentType(mimeType);
            }

            final ImageView2 iv2 = imageView2 == null ? null : new ImageView2(imageView2);

            // 使用原图
            if (iv2 == null || iv2.getWidth() <= 0 || iv2.getWidth() >= 2000) {
                writeLocalFile(filepath, temp, response);
            }
            // 粗略图
            else {
                filepath = checkSafeFilePath(filepath);
                File img = temp ? RebuildConfiguration.getFileOfTemp(filepath) : RebuildConfiguration.getFileOfData(filepath);
                if (!img.exists()) {
                    response.setHeader("Content-Disposition", StringUtils.EMPTY);  // Clean download
                    response.sendError(HttpStatus.NOT_FOUND.value());
                    return;
                }

                writeLocalFile(iv2.thumb(img), response);
            }

        } else {
            // 特殊字符文件名
            String[] path = filepath.split("/");
            path[path.length - 1] = CodecUtils.urlEncode(path[path.length - 1]);
            path[path.length - 1] = path[path.length - 1].replace("+", "%20");
            filepath = StringUtils.join(path, "/");

            if (imageView2 != null) {
                filepath += "?" + imageView2;
            }

            String privateUrl = QiniuCloud.instance().makeUrl(filepath, (int) (cacheTime * 60 * 1.2));
            response.sendRedirect(privateUrl);
        }
    }

    @GetMapping(value = {"download/**", "access/**"})
    public void download(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String filepath = request.getRequestURI();
        ID user = null;

        // 共享查看
        if (request.getRequestURI().contains("/filex/access/")) {
            String e = getParameter(request, "e");
            if (!checkEsign(e)) {
                response.sendError(HttpStatus.FORBIDDEN.value(), Language.L("分享的文件已过期"));
                return;
            }

            filepath = filepath.split("/filex/access/")[1];
        } else {
            user = checkUser(request);
            RbAssert.isAllow(user != null, "Unauthorized access");
            filepath = filepath.split("/filex/download/")[1];
        }

        String attname = getParameter(request, "attname");
        if (StringUtils.isBlank(attname)) {
            attname = QiniuCloud.parseFileName(filepath);
            attname = CodecUtils.urlDecode(attname);
        }

        // 强制从`临时`目录下载
        boolean temp = getBoolParameter(request, "temp");
        // 强制从`数据`目录下载
        boolean data41 = getBoolParameter(request, "data");
        // 强制从本地存储下载
        boolean local = getBoolParameter(request, "local");
        if (!temp) {
            temp = filepath.startsWith("temp/");
            if (temp) filepath = filepath.substring(5);
        }
        if (!data41) {
            data41 = filepath.startsWith("data/");
            if (data41) filepath = filepath.substring(5);
        }

        if (user != null && !isUnsafeAccess(request) && !FilesHelper.isPathReadable(filepath, user)) {
            response.sendError(HttpStatus.FORBIDDEN.value(), Language.L("你没有查看此文件的权限"));
            return;
        }

        boolean inline = getBoolParameter(request, "inline");

        ServletUtils.setNoCacheHeaders(response);

        if (!temp && !data41 && !local && QiniuCloud.instance().available()) {
            String privateUrl = QiniuCloud.instance().makeUrl(filepath);
            if (!inline) privateUrl += "&attname=" + CodecUtils.urlEncode(attname);
            response.sendRedirect(privateUrl);
        } else {

            // v3.4 PDF/HTML 可直接预览
            inline = (filepath.toLowerCase().endsWith(".pdf") || filepath.toLowerCase().endsWith(".html"))
                    && (request.getRequestURI().contains("/filex/access/") || inline);
            // v4.4 关闭 inline 访问
            if (RebuildConfiguration.getBool(ConfigurationItem.SecurityEnhanced)) inline = false;
            inline = false;

            setDownloadHeaders(response, attname, inline);
            writeLocalFile(filepath, temp, response);
        }
    }

    @GetMapping(value = "read-raw")
    public void readRawText(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String filePath = getParameterNotNull(request, "url");
        final String charset = getParameter(request, "charset", AppUtils.UTF8);
        final int cut = getIntParameter(request, "cut");  // MB

        if (CommonsUtils.isExternalUrl(filePath)) {
            String text;
            if (filePath.startsWith(RebuildConfiguration.getHomeUrl())) {
                try {
                    text = OkHttpUtils.get(filePath, null, charset);
                } catch (Exception ex) {
                    text = "ERROR:" + CommonsUtils.getRootMessage(ex);
                }
            } else {
                // v3.7 禁外部地址
                text = "ERROR:URL_NOT_SUPPORTED";
            }

            ServletUtils.setContentType(response, ServletUtils.CT_PLAIN);
            ServletUtils.write(response, text);
            return;
        }

        final ID user = checkUser(request);
        RbAssert.isAllow(user != null, "Unauthorized access");
        if (!isUnsafeAccess(request)) {
            RbAssert.isAllow(FilesHelper.isPathReadable(filePath, user), Language.L("你没有查看此文件的权限"));
        }

        String text;
        if (QiniuCloud.instance().available()) {
            FileInfo fi = QiniuCloud.instance().stat(filePath);
            if (fi == null) {
                text = "ERROR:FILE_NOT_EXISTS";
            } else if (cut > 0 && fi.fsize / 1024 / 1024 > cut) {
                text = "ERROR:FILE_TOO_LARGE";
            } else {
                text = OkHttpUtils.get(QiniuCloud.instance().makeUrl(filePath), null, charset);
            }

        } else {
            // Local storage
            filePath = checkSafeFilePath(filePath);
            File file = RebuildConfiguration.getFileOfData(filePath);

            if (!file.exists()) {
                text = "ERROR:FILE_NOT_EXISTS";
            } else if (cut > 0 && FileUtils.sizeOf(file) / 1024 / 1024 > cut) {
                text = "ERROR:FILE_TOO_LARGE";
            } else {
                text = FileUtils.readFileToString(file, charset);
            }
        }

        ServletUtils.setContentType(response, ServletUtils.CT_PLAIN);
        ServletUtils.write(response, text);
    }

    /**
     * 独立认证检测
     *
     * @param request
     * @return
     */
    protected static ID checkUser(HttpServletRequest request) {
        // 1.session
        ID user = AppUtils.getRequestUser(request);

        // 2.accessToken
        if (user == null) {
            String accessToken = request.getParameter(AppUtils.URL_AUTHTOKEN);
            user = accessToken == null ? null : AuthTokenManager.verifyToken(accessToken);
        }
        // 3.csrfToken
        if (user == null) {
            String csrfToken = request.getParameter(AppUtils.URL_CSRFTOKEN);
            user = csrfToken == null ? null : AuthTokenManager.verifyToken(csrfToken);
        }
        // 4.onceToken
        if (user == null) {
            String onceToken = request.getParameter(AppUtils.URL_ONCETOKEN);
            user = onceToken == null ? null : AuthTokenManager.verifyToken(onceToken);

            // v3.8.5 留存10s
            if (user == null) user = (ID) Application.getCommonsCache().getx("TOKEN4FILE:" + onceToken);
            if (user != null) Application.getCommonsCache().putx("TOKEN4FILE:" + onceToken, user, 10);
        }
        // 5. UnsafeImgAccess
        if (user == null && RebuildConfiguration.getBool(ConfigurationItem.UnsafeImgAccess)) {
            String unsafe = request.getParameter("_UNSAFEIMGACCESS");
            user = NumberUtils.isNumber(unsafe) ? UserService.SYSTEM_USER : null;
        }

        return user;
    }

    // @see FileShareController#makePublicUrl
    private static boolean checkEsign(String e) {
        String check = e == null ? null : Application.getCommonsCache().get(e);
        return "rb".equalsIgnoreCase(check);
    }

    /**
     * 不安全图片访问 (v3.8.5)
     *
     * @param request
     * @return
     */
    private static boolean isUnsafeAccess(HttpServletRequest request) {
        return NumberUtils.isNumber(request.getParameter("_UNSAFEIMGACCESS"))
                && RebuildConfiguration.getBool(ConfigurationItem.UnsafeImgAccess);
    }

    /**
     * 安全路径检查
     *
     * @param filepath
     * @return
     */
    private static String checkSafeFilePath(String filepath) {
        filepath = CodecUtils.urlDecode(filepath);
        filepath = filepath.replace("\\", "/");

        CommonsUtils.checkSafeFilePath(filepath);
        if (filepath.startsWith("_log/") || filepath.contains("/_log/")
                || filepath.startsWith("_backups/") || filepath.contains("/_backups/")
                || filepath.startsWith(".")) {
            throw new SecurityException("Attack path detected : " + CommonsUtils.escapeHtml(filepath));
        }
        return filepath;
    }

    private static boolean writeLocalFile(String filepath, boolean temp, HttpServletResponse response) throws IOException {
        filepath = checkSafeFilePath(filepath);
        File file = temp ? RebuildConfiguration.getFileOfTemp(filepath) : RebuildConfiguration.getFileOfData(filepath);
        return writeLocalFile(file, response);
    }

    /**
     * 本地文件下载
     *
     * @param file
     * @param response
     * @return
     * @throws IOException
     * @see #setDownloadHeaders(HttpServletResponse, String, boolean)
     */
    public static boolean writeLocalFile(File file, HttpServletResponse response) throws IOException {
        if (file == null || !file.exists()) {
            response.setHeader("Content-Disposition", StringUtils.EMPTY);  // Clean download
            response.sendError(HttpStatus.NOT_FOUND.value());
            return false;
        }

        long size = FileUtils.sizeOf(file);
        if (size > 0) response.setHeader("Content-Length", String.valueOf(size));

        try (InputStream fis = Files.newInputStream(file.toPath())) {
            return writeStream(fis, response);
        }
    }

    /**
     * @param is
     * @param response
     * @return
     * @throws IOException
     */
    public static boolean writeStream(InputStream is, HttpServletResponse response) throws IOException {
        response.setContentLength(is.available());

        OutputStream os = response.getOutputStream();
        int count;
        byte[] buffer = new byte[1024 * 1024];
        while ((count = is.read(buffer)) != -1) {
            os.write(buffer, 0, count);
        }
        os.flush();
        return true;
    }

    /**
     * 设置下载 Headers
     *
     * @param response
     * @param attname
     * @param inline
     */
    public static void setDownloadHeaders(HttpServletResponse response, String attname, boolean inline) {
        // be:v4.1
        attname = CodecUtils.urlEncode(attname).replaceAll("\\+", "%20");
        if (inline) {
            response.setHeader("Content-Disposition", "inline; filename=" + attname);
        } else {
            response.setHeader("Content-Disposition", "attachment; filename=" + attname);
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        }
    }

    /**
     * @param resp
     * @param file
     * @throws IOException
     */
    public static void downloadTempFile(HttpServletResponse resp, File file) throws IOException {
        downloadTempFile(resp, file, null, false);
    }

    /**
     * @param resp
     * @param file
     * @param attname
     * @param forceInline
     * @throws IOException
     */
    public static void downloadTempFile(HttpServletResponse resp, File file, String attname, boolean forceInline) throws IOException {
        String url = String.format("/filex/download/%s?temp=yes", CodecUtils.urlEncode(file.getName()));
        if (forceInline) url += "&inline=yes";
        if (attname != null) url += "&attname=" + CodecUtils.urlEncode(attname);
        resp.sendRedirect(AppUtils.getContextPath(url));
    }
}
