/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.service;

import cn.devezhao.persist4j.PersistManagerFactory;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.knowledge.KnowledgeBuilder;
import com.rebuild.core.aibot2.tool.CustomTool;
import com.rebuild.core.aibot2.tool.CustomToolInstance;
import com.rebuild.core.aibot2.tool.CustomToolRegistry;
import com.rebuild.core.aibot2.tool.ToolDefs;
import com.rebuild.core.configuration.BaseConfigurationService;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.general.ShareToManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.service.DataSpecificationException;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.AibotSecretCipher;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * @author devezhao
 * @since 2026/8/12
 */
@Service
@Slf4j
public class AibotConfigService extends BaseConfigurationService {

    private static final Pattern CUSTOM_TOOL_SUFFIX_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,39}$");

    protected AibotConfigService(PersistManagerFactory aPMFactory) {
        super(aPMFactory);
    }

    @Override
    public int getEntityCode() {
        return EntityHelper.AibotConfig;
    }

    @Override
    public Record create(Record record) {
        String type = record.getString("type");
        checkTypeGuard(type);
        checkPublishBindUser(record);
        // AGENT/MINAPP 默认共享给全部用户
        if (StringUtils.isBlank(record.getString("shareTo"))
                && (AibotConfigManager.TYPE_AGENT.equals(type) || AibotConfigManager.TYPE_MINAPP.equals(type))) {
            record.setString("shareTo", ShareToManager.SHARE_ALL);
        }
        checkCustomTool(record, type);
        encryptStoredSecret(record);
        return super.create(record);
    }

    @Override
    public Record update(Record record) {
        Object typeValue = record.getString("type");
        if (typeValue == null && record.getPrimary() != null) {
            typeValue = QueryHelper.queryFieldValue(record.getPrimary(), "type");
        }
        String type = typeValue == null ? null : typeValue.toString();

        checkTypeGuard(type);
        checkPublishBindUser(record);
        record = keepStoredSecret(record);
        checkApiConnectivity(record);
        checkCustomTool(record, type);
        encryptStoredSecret(record);
        return super.update(record);
    }

    @Override
    public int delete(ID recordId) {
        Object type = QueryHelper.queryFieldValue(recordId, "type");
        Object config = QueryHelper.queryFieldValue(recordId, "config");
        int deleted = super.delete(recordId);
        if (deleted > 0 && AibotConfigManager.TYPE_KNOWLEDGE.equals(String.valueOf(type))) {
            KnowledgeBuilder.deleteImages(recordId);
            KnowledgeBuilder.deleteSourceFile(config == null ? null : config.toString());
        }
        return deleted;
    }

    // 模型密钥不再下发浏览器，保存时未携带则沿用已存储的密钥
    private Record keepStoredSecret(Record record) {
        if (record.getPrimary() == null) return record;

        JSONObject conf = (JSONObject) JSONUtils.parseSafe(record.getString("config"));
        if (conf == null || StringUtils.isNotBlank(conf.getString("AibotDSSecret"))) return record;

        Object type = record.getString("type");
        if (type == null) type = QueryHelper.queryFieldValue(record.getPrimary(), "type");
        if (!AibotConfigManager.TYPE_MODEL.equals(String.valueOf(type))
                && !AibotConfigManager.TYPE_CUSTOM_TOOL.equals(String.valueOf(type))) return record;

        Object stored = QueryHelper.queryFieldValue(record.getPrimary(), "config");
        JSONObject storedConf = stored == null ? null : (JSONObject) JSONUtils.parseSafe(stored.toString());
        String secret = storedConf == null ? null : storedConf.getString("AibotDSSecret");
        if (StringUtils.isBlank(secret)) return record;

        conf.put("AibotDSSecret", secret);
        record.setString("config", conf.toJSONString());
        return record;
    }

    private void encryptStoredSecret(Record record) {
        String config = record.getString("config");
        if (StringUtils.isBlank(config)) return;

        JSONObject conf = (JSONObject) JSONUtils.parseSafe(config);
        if (conf == null) return;

        String secret = conf.getString("AibotDSSecret");
        if (StringUtils.isBlank(secret)) return;

        String encrypted = AibotSecretCipher.encryptIfPlain(secret);
        if (!encrypted.equals(secret)) {
            conf.put("AibotDSSecret", encrypted);
            record.setString("config", conf.toJSONString());
        }
    }

    // AGENT 的 API 配置（地址、秘钥、模型）有变更时测试连通性
    private void checkApiConnectivity(Record record) {
        JSONObject conf = (JSONObject) JSONUtils.parseSafe(record.getString("config"));
        if (conf == null) return;

        String type = record.getString("type");
        if (type == null && record.getPrimary() != null) {
            Object t = QueryHelper.queryFieldValue(record.getPrimary(), "type");
            type = t == null ? null : t.toString();
        }
        // 自定义工具的密钥是数据库密码，不做 API 连通性测试
        if (AibotConfigManager.TYPE_CUSTOM_TOOL.equals(type)) return;
        // 引用模型配置的 AGENT 或未自带 API 配置的 AGENT，不测试智能体自身连通性
        if (AibotConfigManager.TYPE_AGENT.equals(type)
                && (StringUtils.isNotBlank(conf.getString("modelConfigId")) || !hasLegacyApiConfig(conf))) {
            return;
        }

        Object stored = QueryHelper.queryFieldValue(record.getPrimary(), "config");
        JSONObject storedConf = stored == null ? null : (JSONObject) JSONUtils.parseSafe(stored.toString());
        if (sameApiConfig(conf, storedConf)) return;

        String error = Config.testApiConnectivity(
                conf.getString("AibotDSUrl"),
                AibotSecretCipher.decryptIfCipher(conf.getString("AibotDSSecret")),
                conf.getString("AibotBaseDefModel"));
        if (error != null) throw new DataSpecificationException(error);
    }

    private static boolean hasLegacyApiConfig(JSONObject conf) {
        return StringUtils.isNotBlank(conf.getString("AibotDSUrl"))
                || StringUtils.isNotBlank(conf.getString("AibotDSSecret"))
                || StringUtils.isNotBlank(conf.getString("AibotBaseDefModel"));
    }

    // 地址/秘钥/模型是否均无变更（仅 AGENT 配置使用这些字段，其他类型恒无变更）
    private static boolean sameApiConfig(JSONObject conf, JSONObject stored) {
        String[] keys = {"AibotDSUrl", "AibotDSSecret", "AibotBaseDefModel"};
        for (String key : keys) {
            String now = StringUtils.trimToEmpty(AibotSecretCipher.decryptIfCipher(conf.getString(key)));
            String old = stored == null ? "" : StringUtils.trimToEmpty(AibotSecretCipher.decryptIfCipher(stored.getString(key)));
            if (!now.equals(old)) return false;
        }
        return true;
    }

    @Override
    protected void throwIfNotSelf(ID cfgid) throws DataSpecificationException {
        if (!UserHelper.isAdmin(UserContextHolder.getUser())) {
            Object type = QueryHelper.queryFieldValue(cfgid, "type");
            checkTypeGuard(type == null ? null : type.toString());
        }
        super.throwIfNotSelf(cfgid);
    }

    // SKILL/KNOWLEDGE/AGENT/MINAPP 仅管理员可操作
    private void checkTypeGuard(String type) {
        if (UserHelper.isAdmin(UserContextHolder.getUser())) return;

        if (AibotConfigManager.TYPE_SKILL.equals(type)
                || AibotConfigManager.TYPE_KNOWLEDGE.equals(type)
                || AibotConfigManager.TYPE_AGENT.equals(type)
                || AibotConfigManager.TYPE_MINAPP.equals(type)
                || AibotConfigManager.TYPE_MODEL.equals(type)
                || AibotConfigManager.TYPE_CUSTOM_TOOL.equals(type)) {
            throw new DataSpecificationException(Language.L("权限不足，访问被阻止"));
        }
    }

    private void checkCustomTool(Record record, String type) {
        if (!AibotConfigManager.TYPE_CUSTOM_TOOL.equals(type)) return;

        String config = record.getString("config");
        if (StringUtils.isBlank(config)) {
            if (record.getPrimary() == null) throw new DataSpecificationException(Language.L("配置内容不能为空"));
            return;
        }

        JSONObject conf = (JSONObject) JSONUtils.parseSafe(config);
        if (conf == null) throw new DataSpecificationException(Language.L("%s格式不正确", Language.L("配置")));

        String toolType = StringUtils.trimToNull(conf.getString("toolType"));
        CustomTool customTool = CustomToolRegistry.get(toolType);
        if (customTool == null) throw new DataSpecificationException(Language.L("未知的工具类型"));
        conf.put("toolType", toolType);

        String suffix = StringUtils.trimToNull(conf.getString("suffix"));
        if (record.getPrimary() != null) {
            Object stored = QueryHelper.queryFieldValue(record.getPrimary(), "config");
            JSONObject storedConf = stored == null ? null : (JSONObject) JSONUtils.parseSafe(stored.toString());
            String storedSuffix = storedConf == null ? null : StringUtils.trimToNull(storedConf.getString("suffix"));
            suffix = suffix == null ? storedSuffix : normalizeCustomToolSuffix(suffix);
            if (storedSuffix != null && !storedSuffix.equals(suffix)) {
                throw new DataSpecificationException(Language.L("名称不可修改"));
            }
        } else {
            suffix = suffix == null ? generateCustomToolSuffix() : normalizeCustomToolSuffix(suffix);
        }
        if (suffix == null) suffix = generateCustomToolSuffix();
        conf.put("suffix", suffix);

        String toolName = CustomToolInstance.toolName(toolType, suffix);
        if (toolName.length() > 64) {
            throw new DataSpecificationException(Language.L("工具名称过长"));
        }

        String error = customTool.validate(conf);
        if (error != null) throw new DataSpecificationException(error);

        checkCustomToolNameUnique(record.getPrimary(), toolName);

        record.setString("name", suffix);
        record.setString("config", conf.toJSONString());
    }

    // 中文/特殊字符名称自动转拼音生成合法工具名后缀
    private static String normalizeCustomToolSuffix(String raw) {
        if (CUSTOM_TOOL_SUFFIX_PATTERN.matcher(raw).matches()) return raw;

        String suffix = CommonsUtils.convertToPinyinString(raw, false).replaceAll("[^A-Za-z0-9_]", "");
        if (suffix.isEmpty()) {
            suffix = generateCustomToolSuffix();
        } else if (!Character.isLetter(suffix.charAt(0))) {
            suffix = "t" + suffix;
        }
        return suffix.length() > 40 ? suffix.substring(0, 40) : suffix;
    }

    private static String generateCustomToolSuffix() {
        return "t" + CommonsUtils.randomHex(true).substring(0, 8);
    }

    private void checkCustomToolNameUnique(ID selfId, String toolName) {
        if (ToolDefs.isBuiltinToolName(toolName)) {
            throw new DataSpecificationException(Language.L("工具名称已存在"));
        }
        for (ConfigBean cb : AibotConfigManager.instance.getCustomToolConfigs()) {
            if (selfId != null && selfId.equals(cb.getID("id"))) continue;
            Object config = cb.getObject("config");
            if (!(config instanceof JSONObject)) continue;
            JSONObject conf = (JSONObject) config;
            String name = CustomToolInstance.toolName(conf.getString("toolType"), conf.getString("suffix"));
            if (toolName.equals(name)) {
                throw new DataSpecificationException(Language.L("工具名称已存在"));
            }
        }
    }

    private void checkPublishBindUser(Record record) {
        String type = record.getString("type");
        if (type == null && record.getPrimary() != null) {
            // 更新记录可能未携带 type
            Object t = QueryHelper.queryFieldValue(record.getPrimary(), "type");
            type = t == null ? null : t.toString();
        }
        if (!AibotConfigManager.TYPE_AGENT.equals(type) && !AibotConfigManager.TYPE_MINAPP.equals(type)) return;

        String config = record.getString("config");
        if (StringUtils.isBlank(config)) return;

        JSONObject conf = (JSONObject) JSONUtils.parseSafe(config);
        if (conf == null) return;

        JSONObject publish = conf.getJSONObject("publish");
        if (publish == null || !publish.getBooleanValue("enabled")) return;

        String bindUser = conf.getString("bindUser");
        if (!ID.isId(bindUser) || !UserHelper.isActive(ID.valueOf(bindUser))) {
            throw new DataSpecificationException(Language.L("公开访问必须绑定有效用户"));
        }
        // 公开访问会以绑定用户身份调用接口与工具，管理员绑定等同于对外放开管理权限
        if (UserHelper.isAdmin(ID.valueOf(bindUser))) {
            throw new DataSpecificationException(Language.L("公开访问绑定的用户不能是管理员，请改用其他账号"));
        }
    }

    @Override
    protected void cleanCache(ID cfgid) {
        AibotConfigManager.instance.clean(cfgid);
    }
}
