/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.api.user;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import cn.devezhao.commons.EncryptUtils;
import com.alibaba.fastjson.JSON;
import com.rebuild.api.ApiContext;
import com.rebuild.api.ApiInvokeException;
import com.rebuild.api.BaseApi;
import com.rebuild.core.Application;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.RebuildApiManager;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.privileges.bizz.ZeroEntry;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.RateLimiters;
import com.rebuild.web.user.signup.LoginAction;
import org.apache.commons.lang.StringUtils;

/**
 * 获取登录 Token 可用于单点登录
 *
 * @author devezhao
 * @since 2019/10/25
 */
public class LoginToken extends BaseApi {

    @Override
    public JSON execute(ApiContext context) throws ApiInvokeException {
        final String user = context.getParameterNotBlank("user");
        final String password = context.getParameter("password");

        if (RateLimiters.LOGIN_TOKEN_4USER.overLimitWhenIncremented("user:" + user)) {
            return formatFailure(Language.L("请求过于频繁，请稍后重试"), ApiInvokeException.ERR_FREQUENCY);
        }

        String hasError;
        if (StringUtils.isBlank(password)) {
            hasError = checkWithoutPassword(context, user);
        } else {
            // 兼容处理
            String salt = "iloverb" + LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE);
            String passwd45 = EncryptUtils.toSHA256Hex(password);
            passwd45 = EncryptUtils.toSHA256Hex(passwd45 + salt);

            hasError = LoginAction.checkUser(user, passwd45);
        }
        if (hasError != null) {
            return formatFailure(hasError);
        }

        User loginUser = Application.getUserStore().getUser(user);
        String loginToken = AuthTokenManager.generateOnceToken(loginUser.getId());

        JSON ret = JSONUtils.toJSONObject(
                new String[]{"login_token", "login_url"},
                new String[]{loginToken, RebuildConfiguration.getHomeUrl("user/login?token=" + loginToken)});
        return formatSuccess(ret);
    }

    /**
     * @param context
     * @param user
     * @return
     * @see LoginAction#checkUser(String, String)
     */
    private String checkWithoutPassword(ApiContext context, String user) {
        final ConfigBean app = context.getAppId() == null
                ? null : RebuildApiManager.instance.getApp(context.getAppId());
        if (app == null || StringUtils.isBlank(app.getString("bindIps"))) {
            return "[password] is required unless IP whitelist bound";
        }

        if (!Application.getUserStore().existsUser(user)) {
            return "Invalid [user]";
        }

        User loginUser = Application.getUserStore().getUser(user);
        if (!loginUser.isActive()
                || !Application.getPrivilegesManager().allow(loginUser.getId(), ZeroEntry.AllowLogin)) {
            return "Invalid [user] : inactive or login not allowed";
        }
        return null;
    }
}
