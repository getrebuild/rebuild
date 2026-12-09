/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support;

import com.rebuild.core.Application;
import com.rebuild.core.BootEnvironmentPostProcessor;
import com.rebuild.core.RebuildException;
import com.rebuild.core.service.PerHourJob;
import com.rebuild.utils.CommonsUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 全局系统配置
 *
 * @author devezhao
 * @see ConfigurationItem
 * @see com.rebuild.core.BootEnvironmentPostProcessor
 * @since 10/14/2018
 */
@Slf4j
public class RebuildConfiguration extends KVStorage {

    /**
     * 获取 RB 数据目录下的文件（或目录）
     *
     * @param filepath
     * @return
     */
    public static File getFileOfData(String filepath) {
        CommonsUtils.checkSafeFilePath(filepath);

        String d = get(ConfigurationItem.DataDirectory);
        File dd = null;
        if (StringUtils.isNotBlank(d)) {
            dd = new File(d);
            if (!dd.exists() && !dd.mkdirs()) {
                log.error("Cannot mkdir for data directory : {}", dd);
            }
        }

        if (dd == null || !dd.exists()) {
            dd = FileUtils.getUserDirectory();
            dd = new File(dd, ".rebuild");
            if (!dd.exists() && !dd.mkdirs()) {
                log.error("Cannot mkdir for data directory : {}", dd);
            }
        }

        if (!dd.exists()) {
            throw new RebuildException("No data directory exists!");
        }

        return StringUtils.isEmpty(filepath) ? dd : new File(dd, filepath);
    }

    /**
     * 获取 RB 临时文件（或目录）。此目录与 JAVA 临时目录不同，同时注意此临时目录文件会定时删除
     *
     * @param filepath
     * @return
     * @see #getFileOfData(String)
     * @see PerHourJob#doCleanTempFiles()
     */
    public static File getFileOfTemp(String filepath) {
        CommonsUtils.checkSafeFilePath(filepath);

        File temp = getFileOfData("temp");
        if (!temp.exists()) {
            if (!temp.mkdirs()) {
                throw new RebuildException("Cannot mkdir for temp directory : " + temp);
            }
        }

        return filepath == null ? temp : new File(temp, filepath);
    }

    /**
     * 云存储地址
     *
     * @return
     */
    public static String getStorageUrl() {
        String[] account = getStorageAccount();
        return account == null ? null : account[3];
    }

    /**
     * 云存储账号
     *
     * @return returns [StorageApiKey, StorageApiSecret, StorageBucket, StorageURL]
     */
    public static String[] getStorageAccount() {
        return getsNoUnset(true,
                ConfigurationItem.StorageApiKey, ConfigurationItem.StorageApiSecret,
                ConfigurationItem.StorageBucket, ConfigurationItem.StorageURL);
    }

    /**
     * 邮件账号
     *
     * @return returns [MailUser, MailPassword, MailAddr, MailName, MailCc, MailBcc, MailSmtpServer]
     */
    public static String[] getMailAccount() {
        String[] set = getsNoUnset(false,
                ConfigurationItem.MailUser, ConfigurationItem.MailPassword, ConfigurationItem.MailAddr, ConfigurationItem.MailName);
        if (set == null) return null;

        String cc = get(ConfigurationItem.MailCc);
        String bcc = get(ConfigurationItem.MailBcc);
        String smtpServer = get(ConfigurationItem.MailSmtpServer);

        return new String[] {
                set[0], set[1], set[2], set[3],
                StringUtils.defaultIfBlank(cc, null),
                StringUtils.defaultIfBlank(bcc, null),
                StringUtils.defaultIfBlank(smtpServer, null)
        };
    }

    /**
     * 短信账号
     *
     * @return returns [SmsUser, SmsPassword, SmsSign]
     */
    public static String[] getSmsAccount() {
        return getsNoUnset(false,
                ConfigurationItem.SmsUser, ConfigurationItem.SmsPassword, ConfigurationItem.SmsSign);
    }

    /**
     * Rex 账号
     *
     * @return returns [AibotDSUrl, AibotDSSecret, AibotBaseDefModel]
     */
    public static String[] getAibotAccount() {
        return getsNoUnset(false,
                ConfigurationItem.AibotDSUrl, ConfigurationItem.AibotDSSecret, ConfigurationItem.AibotBaseDefModel);
    }

    /**
     * 获取绝对 URL
     *
     * @return
     */
    public static String getHomeUrl() {
        return getHomeUrl(null);
    }

    /**
     * 获取绝对 URL
     *
     * @param path 可带有路径，会自动拼接
     * @return
     */
    public static String getHomeUrl(String path) {
        String homeUrl = get(ConfigurationItem.HomeURL);
        if (path != null) homeUrl = joinPath(homeUrl, path);
        else if (!homeUrl.endsWith("/")) homeUrl += "/";
        return homeUrl;
    }

    /**
     * 获取绝对 URL H5
     *
     * @param path
     * @return
     * @see #getHomeUrl(String)
     */
    public static String getMobileUrl(String path) {
        String mobileUrl = BootEnvironmentPostProcessor.getProperty(ConfigurationItem.MobileUrl.name());
        if (mobileUrl != null) {
            return path == null ? mobileUrl : joinPath(mobileUrl, path);
        }

        mobileUrl = "/h5app/";
        if (path != null) mobileUrl = joinPath(mobileUrl, path);
        return getHomeUrl(mobileUrl);
    }

    static String joinPath(String path1, String path2) {
        if (path1.endsWith("/")) path1 = path1.substring(0, path1.length() - 1);
        if (path2.startsWith("/")) path2 = path2.substring(1);
        return path1 + "/" + path2;
    }

    /**
     * 获取多个，任意一个为空都返回 null
     *
     * @param noCache
     * @param items
     * @return
     */
    static String[] getsNoUnset(boolean noCache, ConfigurationItem... items) {
        List<String> list = new ArrayList<>();
        for (ConfigurationItem item : items) {
            String v = get(item, noCache);
            if (StringUtils.isBlank(v)) {
                return null;
            }
            list.add(v);
        }
        return list.toArray(new String[0]);
    }

    /**
     * @param name
     * @return
     */
    public static String get(ConfigurationItem name) {
        return get(name, false);
    }

    /**
     * @param name
     * @param noCache 慎用!!!
     * @return
     */
    public static String get(ConfigurationItem name, boolean noCache) {
        String value = getValue(name.name(), noCache, name.getDefaultValue());
        if (name == ConfigurationItem.AibotDSSecret) {
            value = AibotSecretCipher.decryptIfCipher(value);
        }
        return value;
    }

    /**
     * @param name
     * @return
     */
    public static int getInt(ConfigurationItem name) {
        String s = get(name);
        return s == null
                ? ObjectUtils.getIfNull((Integer) name.getDefaultValue(), 0)
                : NumberUtils.toInt(s);
    }

    /**
     * @param name
     * @return
     */
    public static long getLong(ConfigurationItem name) {
        String s = get(name);
        return s == null
                ? ObjectUtils.getIfNull((Long) name.getDefaultValue(), 0L)
                : NumberUtils.toLong(s);
    }

    /**
     * @param name
     * @return
     */
    public static boolean getBool(ConfigurationItem name) {
        String s = get(name);
        return s == null
                ? ObjectUtils.getIfNull((Boolean) name.getDefaultValue(), false)
                : BooleanUtils.toBoolean(s);
    }

    /**
     * @param name
     * @param value
     */
    public static void set(ConfigurationItem name, Object value) {
        if (ConfigurationItem.inJvmArgs(name.name())) {
            if (name == ConfigurationItem.SN) {
                if (Application.isStateReady()) return;
            } else {
                throw new SecurityException("Attack configuration detected : " + name + "=" + value);
            }
        }
        if (name == ConfigurationItem.AibotDSSecret && value instanceof String) {
            value = AibotSecretCipher.encryptIfPlain((String) value);
        }
        setValue(name.name(), value);
    }
}
