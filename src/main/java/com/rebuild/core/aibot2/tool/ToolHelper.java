/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.dialect.FieldType;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.JsonSchemaValidator;
import com.rebuild.core.aibot2.vector.FileData;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.general.MultiSelectManager;
import com.rebuild.core.configuration.general.PickListManager;
import com.rebuild.core.configuration.general.ShareToManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyField;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.metadata.easymeta.PatternValue;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.dataimport.RecordCheckout;
import com.rebuild.core.service.query.AdvFilterParser;
import com.rebuild.core.service.query.ParseHelper;
import com.rebuild.core.service.trigger.aviator.AviatorUtils;
import com.rebuild.core.support.general.ContentWithFieldVars;
import com.rebuild.core.support.general.FieldValueHelper;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.OkHttpUtils;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.internal.tls.OkHostnameVerifier;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * AI 工具通用帮助类
 *
 * @author devezhao
 * @since 2026/7/24
 */
public class ToolHelper {

    private ToolHelper() {}

    // ----------------------------------------------------------------
    //  外部 URL 安全校验
    // ----------------------------------------------------------------

    private static final String URL_NOT_ALLOWED = "该地址不允许访问，仅支持公网 HTTP/HTTPS 地址";

    /**
     * 归一化并校验外部 URL；请求须使用返回值，保证校验与请求地址一致。
     * 匿名会话（公开访问）拒绝内网地址，登录用户不受限
     *
     * @param url
     * @return
     */
    public static HttpUrl checkUrlSafe(String url) {
        return checkUrlSafe(url, AibotContextHolder.isAnonymous());
    }

    private static HttpUrl checkUrlSafe(String url, boolean anonymous) {
        HttpUrl parsed = HttpUrl.parse(StringUtils.trimToEmpty(url));
        if (parsed == null || !("http".equals(parsed.scheme()) || "https".equals(parsed.scheme()))
                || StringUtils.isBlank(parsed.host())
                || StringUtils.isNotBlank(parsed.username()) || StringUtils.isNotBlank(parsed.password())) {
            throw new KnownToolException("地址格式不正确，需为不含用户名密码的 http/https 完整地址");
        }
        if (anonymous) {
            try {
                CommonsUtils.checkUrlSafe(parsed.toString());
            } catch (Exception ex) {
                throw new KnownToolException(URL_NOT_ALLOWED);
            }
        }
        return parsed;
    }

    /**
     * 构建外部 URL 请求客户端，对每个实际请求（含重定向）做地址安全校验。匿名会话同时拒绝内网地址
     *
     * @param timeoutSeconds <=0 使用默认超时
     * @param followRedirects
     * @return
     */
    public static OkHttpClient newSafeHttpClient(int timeoutSeconds, boolean followRedirects) {
        final boolean anonymous = AibotContextHolder.isAnonymous();
        OkHttpClient.Builder builder = OkHttpUtils.getHttpClient().newBuilder()
                .hostnameVerifier(OkHostnameVerifier.INSTANCE)
                .followRedirects(followRedirects)
                .addNetworkInterceptor(chain -> {
                    checkUrlSafe(chain.request().url().toString(), anonymous);
                    return chain.proceed(chain.request());
                });
        if (anonymous) {
            builder.dns(hostname -> {
                List<InetAddress> addrs = Dns.SYSTEM.lookup(hostname);
                for (InetAddress addr : addrs) {
                    if (CommonsUtils.isInternalAddress(addr)) {
                        throw new KnownToolException(URL_NOT_ALLOWED);
                    }
                }
                return addrs;
            });
        }
        if (timeoutSeconds > 0) {
            builder.connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    .writeTimeout(timeoutSeconds, TimeUnit.SECONDS);
        }
        return builder.build();
    }

    // ----------------------------------------------------------------
    //  参数解析
    // ----------------------------------------------------------------

    /**
     * 解析 ID 参数（可选）。字符串为空或非合法 ID 时返回 null
     *
     * @param idStr
     * @return
     */
    public static ID resolveId(String idStr) {
        return ID.isId(idStr) ? ID.valueOf(idStr) : null;
    }

    /**
     * 解析 ID 参数（必填）。字符串为空或非合法 ID 时抛出异常
     *
     * @param idStr
     * @param notNullParam
     * @return
     */
    public static ID resolveId(String idStr, String notNullParam) {
        if (ID.isId(idStr)) return ID.valueOf(idStr);
        throw new KnownToolException(notNullParam + " 不是有效的 ID: " + idStr);
    }

    /**
     * 解析 ID 参数（必填）并校验实体类型。调用方已知目标实体类型时使用，避免将其他实体的记录 ID 当作目标写入
     *
     * @param idStr
     * @param notNullParam
     * @param entityCode
     * @return
     */
    public static ID resolveId(String idStr, String notNullParam, int entityCode) {
        ID id = resolveId(idStr, notNullParam);
        if (id.getEntityCode() != entityCode) {
            throw new KnownToolException(notNullParam + " 不是 "
                    + EasyMetaFactory.getLabel(MetadataHelper.getEntity(entityCode)) + " 的记录 ID: " + idStr);
        }
        return id;
    }

    /**
     * 校验记录 ID 与目标实体匹配，不匹配时抛出异常（实体类型为运行时解析时使用，区别于按实体码校验的 resolveId）
     *
     * @param recordId
     * @param entity
     */
    public static void checkRecordEntity(ID recordId, Entity entity) {
        if (recordId.getEntityCode() != entity.getEntityCode()) {
            throw new KnownToolException("记录 ID 与实体不匹配 : " + recordId
                    + " 不属于 " + EasyMetaFactory.getLabel(entity)
                    + "，实际属于 " + EasyMetaFactory.getLabel(MetadataHelper.getEntity(recordId.getEntityCode())));
        }
    }

    /**
     * 解析文件 key 参数（支持单个字符串或数组），并校验值域（rb/ 开头的系统内文件标识或 http(s) URL）
     *
     * @param value
     * @return
     */
    public static String resolveFileKeys(Object value) {
        if (value == null) return null;

        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            if (arr.isEmpty()) return null;
            for (Object o : arr) {
                checkFileKey(o == null ? null : o.toString().trim());
            }
            return arr.toJSONString();
        }

        String str = value.toString().trim();
        if (str.isEmpty()) return null;

        checkFileKey(str);
        return JSON.toJSONString(new String[]{str});
    }

    /**
     * 校验文件 key 值域，非法值直接报错以便模型自我纠正
     *
     * @param fileKey
     */
    private static void checkFileKey(String fileKey) {
        if (FileData.isSafeFileKey(fileKey)) return;
        throw new KnownToolException("不支持的文件标识（仅支持 rb/ 开头或 http(s) URL）: " + fileKey);
    }

    /**
     * 解析序号参数（支持单个整数、整数数组及 "1,2" 形式字符串），用于按 list 结果的序号定位条目。
     * 参数非 null 但未解析出任何有效序号时抛出异常，避免静默落入其他定位方式
     *
     * @param value
     * @return 序号列表，参数为 null 时返回空列表
     */
    public static List<Integer> resolveNos(Object value) {
        List<Integer> list = new ArrayList<>();
        if (value == null) return list;

        if (value instanceof java.util.Collection) {
            for (Object o : (java.util.Collection<?>) value) {
                Integer i = parseInt(o);
                if (i != null) list.add(i);
            }
        } else {
            for (String s : value.toString().split(",")) {
                Integer i = parseInt(s);
                if (i != null) list.add(i);
            }
        }
        if (list.isEmpty()) {
            throw new KnownToolException("no 参数无效（应为单个序号或序号数组，如 [1,2]）: " + value);
        }
        return list;
    }

    private static Integer parseInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 解析实体（精确匹配名称、code、标签）
     * 标签命中多个时抛出异常要求询问用户选择（禁止自行决定）。
     * 不做模糊匹配，避免静默命中相邻实体（如想引用明细实体却落到主实体）
     *
     * @param name
     * @return
     */
    public static Entity resolveEntity(String name) {
        if (StringUtils.isBlank(name)) return null;

        // 1. 精确匹配实体名称（名称唯一，直接返回；标签歧义仅在标签匹配分支处理）
        if (MetadataHelper.containsEntity(name)) {
            return MetadataHelper.getEntity(name);
        }

        if (StringUtils.isNumeric(name)) {
            int code = Integer.parseInt(name);
            if (MetadataHelper.containsEntity(code)) {
                return MetadataHelper.getEntity(code);
            }
        }

        List<Entity> exactMatches = new ArrayList<>();
        for (Entity e : MetadataHelper.getEntities()) {
            String label = EasyMetaFactory.getLabel(e);
            if (StringUtils.isBlank(label)) continue;

            // 精确标签匹配（可能有同名实体，不能直接返回）
            if (label.equalsIgnoreCase(name)) exactMatches.add(e);
        }

        if (exactMatches.size() == 1) return exactMatches.get(0);
        if (exactMatches.isEmpty()) return null;

        return throwAmbiguousEntities(name, exactMatches);
    }

    /**
     * 多个实体匹配时抛出异常，明确要求模型询问用户而非自行选择
     *
     * @param name
     * @param matches
     * @return
     */
    private static Entity throwAmbiguousEntities(String name, List<Entity> matches) {
        JSONArray list = new JSONArray();
        for (Entity e : matches) {
            list.add(JSONUtils.toJSONObject(
                    new String[]{"name", "label"},
                    new Object[]{e.getName(), EasyMetaFactory.getLabel(e)}));
        }
        throw new KnownToolException("「" + name + "」匹配到多个实体 : " + list.toJSONString()
                + "。请将候选列表转述给用户并询问具体是哪一个，由用户选择后再继续，禁止自行决定");
    }

    /**
     * 解析字段（支持字段名、标签）。标签重复或未匹配时抛出异常，不自行选择
     *
     * @param entity
     * @param fieldIdent
     * @return
     */
    public static Field resolveField(Entity entity, String fieldIdent) {
        if (StringUtils.isBlank(fieldIdent)) {
            throw new KnownToolException("字段名不能为空");
        }

        if (entity.containsField(fieldIdent)) {
            return entity.getField(fieldIdent);
        }

        List<Field> customMatches = new ArrayList<>();
        Field systemMatch = null;
        for (Field f : entity.getFields()) {
            if (!fieldIdent.equalsIgnoreCase(EasyMetaFactory.getLabel(f))) continue;
            // 自定义字段优先，避免同名标签歧义
            if (!MetadataHelper.isSystemField(f)) customMatches.add(f);
            else if (systemMatch == null) systemMatch = f;
        }

        if (customMatches.size() == 1) return customMatches.get(0);
        if (customMatches.size() > 1) {
            List<String> names = new ArrayList<>();
            for (Field f : customMatches) names.add(f.getName());
            throw new KnownToolException(String.format("字段标签「%s」在实体 %s 中重复，请改用字段名: %s",
                    fieldIdent, entity.getName(), StringUtils.join(names, ", ")));
        }
        if (systemMatch != null) return systemMatch;

        throw new KnownToolException(String.format("字段不存在 : %s.%s %s",
                entity.getName(), fieldIdent, suggestField(entity, fieldIdent)));
    }

    /**
     * 解析字段路径（支持「字段.子字段」跨引用实体，名称或标签均可）
     *
     * @param entity
     * @param path
     * @return
     */
    public static String resolveFieldPath(Entity entity, String path) {
        if (!path.contains(".")) {
            return resolveField(entity, path).getName();
        }

        String[] segs = path.split("\\.");
        Entity current = entity;
        StringBuilder resolved = new StringBuilder();
        for (int i = 0; i < segs.length; i++) {
            Field f = resolveField(current, segs[i]);
            if (resolved.length() > 0) resolved.append(".");
            resolved.append(f.getName());

            if (i < segs.length - 1) {
                if (f.getType() != FieldType.REFERENCE || f.getReferenceEntity() == null) {
                    throw new KnownToolException("字段路径中 " + segs[i] + " 不是引用字段，无法继续向下引用");
                }
                current = f.getReferenceEntity();
            }
        }
        return resolved.toString();
    }

    /**
     * 解析用户（支持 ID、全名、用户名）
     *
     * @param userIdent
     * @return
     */
    public static ID resolveUser(String userIdent) {
        if (StringUtils.isBlank(userIdent)) return null;

        if (ID.isId(userIdent)) {
            // 不校验实体码会把 Account 记录、Team、Department 等 ID 当用户写入下游
            ID id = ID.valueOf(userIdent);
            if (id.getEntityCode() != EntityHelper.User) return null;
            return Application.getUserStore().existsAny(id) ? id : null;
        }

        ID user = UserHelper.findUserByFullName(userIdent);
        if (user == null && Application.getUserStore().existsName(userIdent)) {
            user = Application.getUserStore().getUser(userIdent).getId();
        }
        return user;
    }

    // ----------------------------------------------------------------
    //  字段/实体提示
    // ----------------------------------------------------------------

    /**
     * 字段值格式要求提示（直接取 PatternValue 生效的正则，自定义 advPattern 优先），无格式约束时返回 null
     *
     * @param field
     * @return
     */
    static String fieldFormatHint(Field field) {
        EasyField easyField = EasyMetaFactory.valueOf(field);
        if (!(easyField instanceof PatternValue)) return null;

        Pattern pattern = ((PatternValue) easyField).getPattern();
        return pattern == null ? null : "须匹配正则 " + pattern.pattern();
    }

    /**
     * 模糊匹配相似字段名
     *
     * @param entity
     * @param fieldName
     * @return
     */
    public static String suggestField(Entity entity, String fieldName) {
        if (StringUtils.isBlank(fieldName)) return "";

        String lower = fieldName.toLowerCase();
        List<String> candidates = new ArrayList<>();

        for (Field f : entity.getFields()) {
            if (MetadataHelper.isSystemField(f)) continue;
            String fn = f.getName().toLowerCase();
            if (fn.contains(lower) || lower.contains(fn)) {
                candidates.add(f.getName());
            }
        }

        if (candidates.isEmpty()) return "";
        return candidates.size() == 1
                ? "，你是否想用 " + candidates.get(0) + "？"
                : "，相似字段: " + StringUtils.join(candidates, ", ");
    }

    /**
     * 模糊匹配相似实体名
     *
     * @param entityName
     * @return
     */
    public static String suggestEntity(String entityName) {
        if (StringUtils.isBlank(entityName)) return "";

        String lower = entityName.toLowerCase();
        List<String> candidates = new ArrayList<>();

        for (Entity e : MetadataHelper.getEntities()) {
            if (!MetadataHelper.isBusinessEntity(e)) continue;

            String eName = e.getName().toLowerCase();
            String eLabel = EasyMetaFactory.getLabel(e);
            String eLabelLower = eLabel != null ? eLabel.toLowerCase() : "";

            if (eName.contains(lower) || lower.contains(eName)
                    || eLabelLower.contains(lower) || lower.contains(eLabelLower)) {
                candidates.add(eLabel + "(" + e.getName() + ")");
            }
        }

        if (candidates.isEmpty()) return "";
        return candidates.size() == 1
                ? "，你是否想用 " + candidates.get(0) + "？"
                : "，相似实体: " + StringUtils.join(candidates, ", ");
    }

    /**
     * 列出实体中可用的字段名
     *
     * @param entity
     * @return
     */
    public static String listFields(Entity entity) {
        List<String> fields = new ArrayList<>();
        for (Field f : entity.getFields()) {
            if (MetadataHelper.isSystemField(f)) continue;
            fields.add(f.getName());
        }
        return fields.isEmpty() ? "（无）" : StringUtils.join(fields, ", ");
    }

    // ----------------------------------------------------------------
    //  过滤条件
    // ----------------------------------------------------------------

    /**
     * 构建过滤表达式 AdvFilterParser
     *
     * @param entity
     * @param filter
     * @param equation
     * @return
     */
    public static JSONObject buildFilterExpr(Entity entity, JSONArray filter, String equation) {
        JSONObject filterExpr = new JSONObject();
        filterExpr.put("entity", entity.getName());
        filterExpr.put("items", filter != null ? filter : new JSONArray());
        if (StringUtils.isNotBlank(equation)) {
            filterExpr.put("equation", equation);
        }
        return filterExpr;
    }

    /**
     * 校验过滤条件。除了结构合法性，还会检查字段名是否真实存在
     *
     * @param entity
     * @param filterExpr
     */
    public static void validateFilter(Entity entity, JSONObject filterExpr) {
        // 外层实体已解析，filter 内的同名实体标签统一为真实名称；不同实体仍由解析器报错
        String filterEntity = filterExpr.getString("entity");
        if (StringUtils.isBlank(filterEntity)) {
            filterExpr.put("entity", entity.getName());
        } else {
            try {
                Entity useEntity = resolveEntity(filterEntity);
                if (useEntity != null && useEntity.getEntityCode() == entity.getEntityCode()) {
                    filterExpr.put("entity", entity.getName());
                }
            } catch (KnownToolException ignored) {
                // 保留原值，由解析器给出实体不一致错误
            }
        }

        boolean validFilter;
        try {
            validFilter = ParseHelper.validAdvFilter(filterExpr);
        } catch (Exception ex) {
            throw new KnownToolException("过滤条件无效 : items 必须是条件数组，请按 GetConfigSchema(schema=adv-filter) 填写");
        }
        if (!validFilter) {
            throw new KnownToolException("过滤条件无效 : 缺少有效的条件项 (items)，请按 GetConfigSchema(schema=adv-filter) 填写条件数组");
        }

        AdvFilterParser parser;
        String whereClause;
        try {
            parser = new AdvFilterParser(filterExpr, entity);
            whereClause = parser.toSqlWhere();
        } catch (Exception ex) {
            throw new KnownToolException("过滤条件解析失败 : " + CommonsUtils.getRootMessage(ex), ex);
        }
        checkParseErrors(parser);
        if (StringUtils.isBlank(whereClause)) {
            throw new KnownToolException("过滤条件无效 : 未生成有效查询条件，请确认条件字段、操作符与值");
        }
    }

    /**
     * @param parser
     */
    private static void checkParseErrors(AdvFilterParser parser) {
        List<String> parseErrors;
        try {
            parseErrors = parser.getParseErrors();
        } catch (Exception ignored) {
            return;
        }
        if (!parseErrors.isEmpty()) {
            throw new KnownToolException("过滤条件中存在无效配置项，请确认使用了 ListEntities 返回的真实字段名。"
                    + "无效项: " + joinErrors(parseErrors));
        }
    }

    /**
     * 解析配置中的固定值（VFIXED）。运行时按字面值写入（见 EntityRecordCreator#setValueByLiteral），
     * 不是字段名；下拉列表须存选项 ID、多选须存位掩码值，此处允许直接传选项文本并转换
     *
     * @param targetField 目标字段，为空时原样返回
     * @param value
     * @return
     */
    public static String resolveFixedValue(Field targetField, String value) {
        // {CURRENT}/{RAND} 等系统变量由运行时取值
        if (targetField == null || StringUtils.isBlank(value)
                || FieldValueHelper.isCurrentVar(value) || FieldValueHelper._RAND.equals(value)) {
            return value;
        }

        DisplayType dt = EasyMetaFactory.getDisplayType(targetField);
        if (dt == DisplayType.PICKLIST) {
            if (ID.isId(value) && ID.valueOf(value).getEntityCode() == EntityHelper.PickList) {
                ID valId = ID.valueOf(value);
                // 选项 ID 须属于目标字段的选项（含隐藏），否则运行时落成悬空引用
                for (ConfigBean e : PickListManager.instance.getPickListRaw(targetField, true)) {
                    if (valId.equals(e.getID("id"))) return value;
                }
                throw new KnownToolException(String.format(
                        "固定值无效 : %s。选项 ID 不在目标字段 %s(%s) 的可用选项中，可用选项: %s",
                        value, EasyMetaFactory.getLabel(targetField), targetField.getName(),
                        buildOptionsDesc(targetField)));
            }

            ID itemId = PickListManager.instance.findItemByLabel(value, targetField);
            if (itemId == null) {
                throw new KnownToolException(String.format(
                        "固定值无效 : %s。目标字段 %s(%s) 是下拉列表，须填选项文本或选项 ID，可用选项: %s",
                        value, EasyMetaFactory.getLabel(targetField), targetField.getName(),
                        buildOptionsDesc(targetField)));
            }
            return itemId.toLiteral();
        }

        // 多选存位掩码 long：允许传选项文本（多个用逗号分隔）或直接传掩码数字，与数据导入口径一致
        if (dt == DisplayType.MULTISELECT) {
            long mask = 0;
            for (String s : value.split(RecordCheckout.MVAL_SPLIT)) {
                mask += MultiSelectManager.instance.findMultiItemByLabel(s.trim(), targetField);
            }
            if (mask == 0) {
                try {
                    long numMask = Long.parseLong(value.trim());
                    if (MultiSelectManager.instance.isValidMask(numMask, targetField)) return String.valueOf(numMask);
                } catch (NumberFormatException ignored) {
                }
                throw new KnownToolException(String.format(
                        "固定值无效 : %s。目标字段 %s(%s) 是多选，须填选项文本（多个用逗号分隔）或位掩码值，可用选项: %s",
                        value, EasyMetaFactory.getLabel(targetField), targetField.getName(),
                        buildOptionsDesc(targetField)));
            }
            return String.valueOf(mask);
        }

        return value;
    }

    // 下拉/多选字段的可用选项文本，供固定值无效时报错提示
    private static String buildOptionsDesc(Field field) {
        List<String> options = new ArrayList<>();
        for (ConfigBean e : PickListManager.instance.getPickListRaw(field, false)) {
            options.add(e.getString("text"));
        }
        return StringUtils.join(options, "、");
    }

    /**
     * 找出公式中运行时取不到值的变量。各求值入口只把 `{字段名}` 形式的变量注入环境，
     * 直接书写的裸标识符（如 recordId）能通过语法检查，运行时取到 null 且不报错，属静默失效
     *
     * @param formula 公式，可含 {{{{ }}}} 包裹
     * @return 取不到值的变量名
     */
    public static List<String> findUnresolvedFormulaVars(String formula) {
        if (StringUtils.isBlank(formula)) return Collections.emptyList();

        String script = formula;
        if (script.startsWith(AviatorUtils.CODE_PREFIX) && script.endsWith(AviatorUtils.CODE_SUFFIX)
                && script.length() > AviatorUtils.CODE_PREFIX.length() + AviatorUtils.CODE_SUFFIX.length()) {
            script = script.substring(AviatorUtils.CODE_PREFIX.length(), script.length() - AviatorUtils.CODE_SUFFIX.length());
        }

        Set<String> definedVars = new HashSet<>();
        definedVars.add("__FormData");  // 由 AviatorUtils#eval 注入

        for (String var : ContentWithFieldVars.matchsVars(script)) {
            // 与引擎一致，`{^字段名}` 求值时替换为 `_字段名`
            String envKey = var.replace("^", "_");
            script = script.replace("{" + var + "}", envKey);
            definedVars.add(envKey);
            // 点连接路径（如 refField.subField）在引擎中是一个完整变量名，编译结果只暴露其根名
            int dot = envKey.indexOf('.');
            if (dot > 0) definedVars.add(envKey.substring(0, dot));
        }

        List<String> unresolved = new ArrayList<>();
        try {
            // 一次性校验脚本不入缓存，避免污染 Aviator 表达式缓存
            for (String var : AviatorUtils.getInstance().compile(script, false).getVariableNames()) {
                if (!definedVars.contains(var)) unresolved.add(var);
            }
        } catch (Exception ignored) {
            // 语法错误由调用方单独报告
        }
        return unresolved;
    }

    /**
     * 解析过滤条件为 SQL 子句
     *
     * @param entity
     * @param filter
     * @param equation
     * @return
     */
    public static String parseFilterToWhere(Entity entity, JSONArray filter, String equation) {
        if (CollectionUtils.isEmpty(filter)) return null;
        JSONObject filterExpr = buildFilterExpr(entity, filter, equation);
        AdvFilterParser parser;
        String whereClause;
        try {
            parser = new AdvFilterParser(filterExpr, entity);
            whereClause = parser.toSqlWhere();
        } catch (Exception ex) {
            throw new KnownToolException("过滤条件解析失败 : " + CommonsUtils.getRootMessage(ex), ex);
        }
        checkParseErrors(parser);
        if (StringUtils.isBlank(whereClause)) {
            throw new KnownToolException("过滤条件无效 : 未生成有效查询条件，请确认条件字段、操作符与值");
        }
        return whereClause;
    }

    // ----------------------------------------------------------------
    //  查询结果构建
    // ----------------------------------------------------------------

    /**
     * 构建查询字段列表（不含主键和名称字段，它们会被单独添加）
     *
     * @param entity
     * @param fields
     * @param invalidFields
     * @return
     */
    public static List<String> buildQueryFields(Entity entity, String fields, JSONArray invalidFields) {
        Set<String> result = new LinkedHashSet<>();
        Field primaryField = entity.getPrimaryField();
        Field nameField = entity.getNameField();

        if (StringUtils.isBlank(fields)) {
            for (Field f : entity.getFields()) {
                if (MetadataHelper.isSystemField(f)) continue;
                if (f.getType() == FieldType.PRIMARY) continue;
                if (!EasyMetaFactory.valueOf(f).isQueryable()) continue;
                String fn = f.getName();
                if (fn.equals(primaryField.getName())) continue;
                if (nameField != null && fn.equals(nameField.getName())) continue;
                result.add(fn);
            }
        } else {
            for (String f : fields.split("[,;]")) {
                f = f.trim();
                if (StringUtils.isBlank(f)) continue;
                // 使用 resolveField 支持字段名和中文标签，返回真实字段名
                try {
                    Field field = resolveField(entity, f);
                    String fn = field.getName();
                    if (fn.equals(primaryField.getName())) continue;
                    if (nameField != null && fn.equals(nameField.getName())) continue;
                    result.add(fn);
                } catch (KnownToolException ex) {
                    if (invalidFields != null) {
                        JSONObject invalid = new JSONObject();
                        invalid.put("name", f);
                        String suggestion = ToolHelper.suggestField(entity, f);
                        if (StringUtils.isNotBlank(suggestion)) invalid.put("suggestion", suggestion);
                        invalidFields.add(invalid);
                    }
                }
            }
        }

        return new ArrayList<>(result);
    }

    /**
     * 构建 SQL 字段列表
     *
     * @param primaryField
     * @param nameField
     * @param queryFields
     * @return
     */
    public static String buildFieldsSql(Field primaryField, Field nameField, List<String> queryFields) {
        List<String> fields = new ArrayList<>();
        fields.add(primaryField.getName());
        if (nameField != null && !nameField.getName().equals(primaryField.getName())) {
            fields.add(nameField.getName());
        }
        fields.addAll(queryFields);
        return StringUtils.join(fields, ",");
    }

    /**
     * 将查询结果行构建为 JSON 对象
     *
     * @param entity
     * @param primaryField
     * @param nameField
     * @param queryFields
     * @param row
     * @return
     */
    public static JSONObject buildRecordJson(Entity entity, Field primaryField, Field nameField, List<String> queryFields, Object[] row) {
        JSONObject record = new JSONObject();
        int idx = 0;

        record.put("id", wrapFieldValue(row[idx], primaryField));
        idx++;

        if (nameField != null && !nameField.getName().equals(primaryField.getName())) {
            record.put("name", wrapFieldValue(row[idx], nameField));
            idx++;
        }

        for (String fieldName : queryFields) {
            Field field = entity.getField(fieldName);
            record.put(fieldName, wrapFieldValue(row[idx], field));
            idx++;
        }

        return record;
    }

    /**
     * 包装字段值为可读格式
     *
     * @param value
     * @param field
     * @return
     */
    public static Object wrapFieldValue(Object value, Field field) {
        return FieldValueHelper.wrapFieldValue(value, field, true);
    }

    // ----------------------------------------------------------------
    //  通用工具
    // ----------------------------------------------------------------

    /**
     * 拼接错误明细（限制条数避免过长）
     *
     * @param errors
     * @return
     */
    public static String joinErrors(List<String> errors) {
        if (CollectionUtils.isEmpty(errors)) return "";
        List<String> use = errors.size() > 5 ? errors.subList(0, 5) : errors;
        String s = StringUtils.join(use, "；");
        return errors.size() > 5 ? s + "（等共 " + errors.size() + " 条错误）" : s;
    }

    /**
     * 校验 JSON Schema，不符合规范则抛出 KnownToolException（供 AI 反馈自修复）
     *
     * @param schemaName
     * @param data
     * @param label 数据名称（如「图表配置」），用于错误提示
     */
    public static void validateSchema(String schemaName, Object data, String label) {
        List<String> errors = JsonSchemaValidator.validateErrors(schemaName, data);
        if (CollectionUtils.isEmpty(errors)) return;

        throw new KnownToolException(label + "不符合规范 : " + joinErrors(errors)
                + "。请修正后重试，可用 GetConfigSchema(schema=" + schemaName + ") 查看完整定义");
    }

    /**
     * 共享范围是否仅创建人可见。仅管理员可共享给全部用户；非管理员或非法取值统一按 SELF 处理
     *
     * @param args
     * @return
     */
    public static boolean isShareSelf(JSONObject args) {
        String shareArg = StringUtils.defaultIfBlank(args.getString("shareTo"), ShareToManager.SHARE_ALL);
        return !ShareToManager.SHARE_ALL.equalsIgnoreCase(shareArg)
                || !UserHelper.isAdmin(UserContextHolder.getUser());
    }

    /**
     * 构建带临时下载令牌的文件下载地址
     *
     * @param fileKey
     * @param attName
     * @param temp
     * @param expiresSeconds
     * @return
     */
    public static String buildDownloadUrl(String fileKey, String attName, boolean temp, int expiresSeconds) {
        String fileUrl = String.format("/filex/download/%s?%s_csrfToken=%s&attname=%s",
                CodecUtils.urlEncode(fileKey).replace("%2F", "/"),
                temp ? "temp=yes&" : "",
                AuthTokenManager.generateCsrfToken(expiresSeconds, UserService.AIBOT_USER),
                CodecUtils.urlEncode(attName));
        return AppUtils.getContextPath(fileUrl);
    }

    /**
     * 尝试将文本解析为 JSON，失败时原样返回字符串；空文本返回 null
     *
     * @param text
     * @return
     */
    public static Object parseJsonOrRaw(String text) {
        if (StringUtils.isBlank(text)) return null;
        try {
            return JSONUtils.parseSafe(text);
        } catch (Exception ex) {
            return text;
        }
    }

    /**
     * 安全解析为 JSONObject，空文本、非法或非对象时返回 null
     *
     * @param text
     * @return
     */
    public static JSONObject parseObject(String text) {
        if (StringUtils.isBlank(text)) return null;
        try {
            return JSON.parseObject(text);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * JSON 压缩为单行紧凑格式
     *
     * @param text
     * @return
     */
    public static String compactJson(String text) {
        if (JSONUtils.wellFormat(text)) {
            try {
                return JSON.toJSONString(JSON.parse(text));
            } catch (Exception ignored) {
            }
        }
        return text;
    }
}
