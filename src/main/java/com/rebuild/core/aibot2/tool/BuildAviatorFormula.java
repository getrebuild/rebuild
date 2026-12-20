/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.metadata.MissingMetaExcetion;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.MetadataSorter;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.AdminGuard;
import com.rebuild.core.service.trigger.aviator.AviatorUtils;
import com.rebuild.core.support.License;
import com.rebuild.core.support.general.ContentWithFieldVars;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/9/9
 */
@Slf4j
public class BuildAviatorFormula implements Tool, AdminGuard {

    @Override
    public boolean isOnDemand() {
        return true;
    }

    // 可用函数 {name, usage, returnType, category}
    private static final String[][] FUNCTIONS = {
            {"DATEDIFF", "DATEDIFF($date1, $date2, [H|D|M|Y])", "Number", "Date"},
            {"DATEADD", "DATEADD($date, $number, [H|D|M|Y])", "Date", "Date"},
            {"DATESUB", "DATESUB($date, $number, [H|D|M|Y])", "Date", "Date"},
            {"CURRENTUSER", "CURRENTUSER()", "ID", "System"},
            {"CURRENTBIZUNIT", "CURRENTBIZUNIT()", "ID", "System"},
            {"CURRENTDATE", "CURRENTDATE()", "Date", "Date"},
            {"CHINESEYUAN", "CHINESEYUAN($number)", "String", "Text"},
            {"TEXT", "TEXT($id|$id[], [$defaultValue], [$separator], [$labelFieldName])", "String", "Text"},
            {"ISNULL", "ISNULL($any)", "Boolean", "System"},
            {"CHINESEDATE", "CHINESEDATE($date, [$traditional])", "String", "Date"},
            {"TODATE", "TODATE($dateStr, [$format])", "Date", "Date"},
            {"TOSTR", "TOSTR($object)", "String", "Text"},
            {"IFNULL", "IFNULL($any, $default)", "Object", "System"},
            {"ISEQUALS", "ISEQUALS($a, $b)", "Boolean", "System"},
            {"LOCATIONDISTANCE", "LOCATIONDISTANCE($location1, $location2)", "Number", "Other"},
            {"REQUEST", "REQUEST($url, [$defaultValue])", "String", "Query"},
            {"SQLQUERY", "SQLQUERY($sql, [$param1...9])", "Object", "Query"},
            {"ID", "ID($text, $entity)", "ID", "System"},
            {"DATEPICKAT", "DATEPICKAT($date, [$unit])", "Date", "Date"},
            {"CONCATID", "CONCATID($id1, $id2[, $id3, $id4, $id5])", "String", "Text"},
            {"CONCATARRAY", "CONCATARRAY($obj1, $obj2[, $obj3, $obj4, $obj5])", "Array", "Text"},
            {"HANLPSEG", "HANLPSEG($text, [$keepNature])", "String", "Text"},
            {"HANLPSIM", "HANLPSIM($text1, $text2)", "Number", "Text"},
            {"HANLPPINY", "HANLPPINY($text, [$firstChar])", "String", "Text"},
            {"PDFMERGE", "PDFMERGE($outName, $pdf1, [$pdf2...9])", "Object", "File"},
            {"ZIP", "ZIP($outName, $file1, [$file2...9])", "Object", "File"},
            {"REPORT", "REPORT($reportId, $recordId, [$forcePdf, $uploadPath])", "Object", "File"},
            {"AIASK", "AIASK($userContent, [$file, $prompt, $agent])", "String", "Other"},
            {"OVERTIME", "OVERTIME($startTime, $endTime, [$workStart, $workEnd])", "Number", "Date"},
    };

    // 依赖商业模块注册的函数，免费版不可用
    private static final Set<String> COMMERCIAL_FUNCTIONS = new HashSet<>(Arrays.asList(
            "LOCATIONDISTANCE", "REQUEST", "SQLQUERY", "ID", "DATEPICKAT", "CONCATID", "CONCATARRAY",
            "HANLPSEG", "HANLPSIM", "HANLPPINY", "PDFMERGE", "ZIP", "REPORT", "AIASK", "OVERTIME"));

    // build 动作的关键词匹配规则
    private static final String[][] BUILD_KEYWORDS = {
            {"DATEDIFF", "日期差,天数,小时,相差,间隔,diff"},
            {"DATEADD", "日期加,加天,加月,加年,add"},
            {"DATESUB", "日期减,减天,sub"},
            {"IFNULL", "为空,默认,空值,null,default"},
            {"ISEQUALS", "相等,等于,equals"},
            {"CHINESEYUAN", "中文金额,大写,人民币,yuan"},
            {"CURRENTUSER", "当前用户,当前人,登录用户,currentUser"},
            {"CURRENTDATE", "当前日期,当前时间,now,today"},
            {"CONCATID", "拼接ID,合并ID,concat"},
            {"CONCATARRAY", "拼接数组,合并,concatArray"},
            {"SQLQUERY", "SQLQUERY,SQL语句,sql查询,原生SQL"},
            {"TEXT", "文本化,显示名称,text"},
            {"TODATE", "转日期,字符串转日期,parseDate"},
            {"TOSTR", "转字符串,toString,toStr"},
            {"ISNULL", "是否为空,空判断,isEmpty"},
            {"LOCATIONDISTANCE", "距离,位置,gps,distance"},
            {"HANLPSEG", "分词,segment"},
            {"HANLPPINY", "拼音,pinyin"},
            {"REPORT", "报表,report,导出"},
    };

    // 高危函数的风险披露。这两个函数为产品既有能力（管理端 UI 同样可用），不删除但须在模型组装公式前告知
    private static final Map<String, String> FUNCTION_RISKS = new HashMap<>();
    static {
        FUNCTION_RISKS.put("SQLQUERY", "高危：绕过数据权限直接执行 SELECT，可读取任意表（含用户口令哈希、密钥配置）。"
                + "仅在用户明确要求且确认无常规字段/聚合方案时使用，须在回复中提示用户该公式不受数据权限约束");
        FUNCTION_RISKS.put("REQUEST", "高危：向外部地址发起 HTTP 请求，存在数据外发与 SSRF 风险。"
                + "仅可使用受信任的固定地址，不得拼接记录中的用户输入");
    }

    @Override
    public Object tool(String arguments) throws Exception {
        JSONObject args = JSON.parseObject(arguments);
        String action = args.getString("action");
        if (StringUtils.isBlank(action)) {
            throw new KnownToolException("action 不能为空，可用值: list-functions, validate, help, build");
        }

        switch (action) {
            case "list-functions":
                return listFunctions();
            case "validate":
                return validate(args);
            case "help":
                return help();
            case "build":
                return build(args);
            default:
                throw new KnownToolException("无效 action: " + action + "，可用值: list-functions, validate, help, build");
        }
    }

    // ----------------------------------------------------------------
    // list-functions
    // ----------------------------------------------------------------

    private Object listFunctions() {
        boolean rbvAttached = License.isRbvAttached();
        JSONArray funcs = new JSONArray();

        for (String[] desc : FUNCTIONS) {
            if (!rbvAttached && COMMERCIAL_FUNCTIONS.contains(desc[0])) continue;
            funcs.add(buildFuncItem(desc[0], desc[1], desc[2], desc[3]));
        }

        JSONObject result = new JSONObject(true);
        result.put("functions", funcs);
        result.put("operators", buildOperatorsDesc());
        result.put("stringUtils", "Apache Commons Lang3 StringUtils 静态方法，调用格式 StringUtils.method(args)，如 StringUtils.substring($str, 0, 10)、StringUtils.isBlank($str)");
        result.put("total", funcs.size());
        if (!rbvAttached) {
            result.put("note", "HTTP、SQL、拼音分词、文件、AI 等高级函数为商业版能力，当前版本不可用");
        }
        return result;
    }

    private JSONObject buildFuncItem(String name, String usage, String returnType, String category) {
        JSONObject item = new JSONObject(true);
        item.put("name", name);
        item.put("usage", usage);
        item.put("return", returnType);
        item.put("category", category);
        String risk = FUNCTION_RISKS.get(name);
        if (risk != null) item.put("risk", risk);
        return item;
    }

    private JSONObject buildOperatorsDesc() {
        JSONObject ops = new JSONObject(true);
        ops.put("arithmetic", "+, -, *, /, % (数字运算)");
        ops.put("comparison", ">, <, >=, <=, ==, != (比较运算)");
        ops.put("logical", "&&, ||, ! (逻辑运算)");
        ops.put("date", "日期 + 数字(加天数), 日期 - 数字(减天数), 日期 - 日期(天数差), 日期之间可直接比较大小(>, <, ==等)");
        return ops;
    }

    // ----------------------------------------------------------------
    // validate
    // ----------------------------------------------------------------

    private Object validate(JSONObject args) {
        String formula = args.getString("formula");
        if (StringUtils.isBlank(formula)) {
            throw new KnownToolException("formula 不能为空");
        }

        String entityName = args.getString("entity");
        String context = args.getString("context");

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // 1. 清洗公式
        boolean startsCode = formula.startsWith(AviatorUtils.CODE_PREFIX);
        boolean useCode = startsCode
                && formula.length() > AviatorUtils.CODE_PREFIX.length() + AviatorUtils.CODE_SUFFIX.length()
                && formula.endsWith(AviatorUtils.CODE_SUFFIX);
        String clearFormula;
        if (useCode) {
            clearFormula = formula.substring(AviatorUtils.CODE_PREFIX.length(),
                    formula.length() - AviatorUtils.CODE_SUFFIX.length());
        } else {
            // 包裹不完整时按简单公式做字符替换会掩盖真实问题，须显式报错
            if (startsCode) {
                errors.add("高级公式须以 {{{{ 开头并以 }}}} 结尾");
            }
            clearFormula = formula.replace("×", "*").replace("÷", "/").replace("`", "\"");
        }

        // 2. 语法校验（`{字段}` 的替换由 validateFormulaSyntax 统一处理）
        boolean syntaxValid = validateFormulaSyntax(clearFormula);
        if (!syntaxValid) {
            errors.add("AviatorScript 语法错误，请检查表达式语法");
        }

        // 未写成 {字段名} 的裸变量不在求值环境中，运行时取到 null 且不报错，须显式提示
        if (syntaxValid) {
            for (String var : ToolHelper.findUnresolvedFormulaVars(clearFormula)) {
                errors.add("变量 " + var + " 运行时取不到值。引用字段须写成 {字段名} 形式，"
                        + "取当前时间用 CURRENTDATE()，取当前用户用 CURRENTUSER()");
            }
        }

        // 3. 字段变量校验
        JSONArray fieldVars = new JSONArray();
        Entity entity = null;
        if (StringUtils.isNotBlank(entityName)) {
            entity = ToolHelper.resolveEntity(entityName);
            if (entity == null) {
                errors.add("未知实体: " + entityName + ToolHelper.suggestEntity(entityName));
            } else {
                Set<String> vars = ContentWithFieldVars.matchsVars(clearFormula);
                for (String var : vars) {
                    JSONObject varInfo = new JSONObject(true);
                    varInfo.put("name", var);

                    // {NOW}/{CURRENT} 仅在通知等文本内容中有效，公式里会被当作字段名解析而报错；
                    // {ID} 同样不走公式求值路径（见 help 中的说明），口径需一致
                    if ("NOW".equals(var) || "CURRENT".equals(var) || "ID".equals(var)) {
                        varInfo.put("valid", false);
                        String hint = "ID".equals(var)
                                ? "公式中不支持 {ID}，取主键请直接使用真实主键字段名（见 ListEntities 返回结果）"
                                : "公式中不支持 {" + var + "}（该占位符仅用于通知等文本内容），取当前时间请改用 CURRENTDATE()";
                        varInfo.put("error", hint);
                        errors.add(hint);
                        fieldVars.add(varInfo);
                        continue;
                    }

                    // 目标字段变量 {^fieldName}
                    boolean isTargetVar = var.startsWith("^");
                    String fieldName = isTargetVar ? var.substring(1) : var;

                    try {
                        if (isTargetVar) {
                            // 目标字段校验需要目标实体，此处仅提示
                            varInfo.put("type", "target-field");
                            varInfo.put("valid", true);
                            varInfo.put("note", "目标记录字段变量，仅在字段更新(FIELDWRITEBACK)场景有效，运行时替换为目标记录值");
                        } else {
                            Field field = MetadataHelper.getLastJoinField(entity, fieldName);
                            if (field != null) {
                                varInfo.put("type", EasyMetaFactory.getDisplayType(field).name());
                                varInfo.put("label", EasyMetaFactory.getLabel(field));
                                varInfo.put("valid", true);
                            } else {
                                varInfo.put("valid", false);
                                varInfo.put("error", "字段不存在: " + fieldName);
                                errors.add("字段变量不存在: {" + fieldName + "}，请用 ListEntities 查看实体真实字段名");
                            }
                        }
                    } catch (MissingMetaExcetion ex) {
                        varInfo.put("valid", false);
                        varInfo.put("error", ex.getMessage());
                        errors.add("字段变量无效: {" + fieldName + "} - " + ex.getMessage());
                    }

                    fieldVars.add(varInfo);
                }
            }
        } else {
            // 未提供实体，仅提取变量名不做校验
            Set<String> vars = ContentWithFieldVars.matchsVars(clearFormula);
            fieldVars.addAll(vars);
            if (!vars.isEmpty()) {
                warnings.add("未提供 entity 参数，字段变量仅提取未校验有效性");
            }
        }

        // 4. data-validate 场景提示
        if ("data-validate".equals(context) && syntaxValid) {
            warnings.add("数据校验公式应返回布尔值(true/false)，非布尔值会被视为 false");
        }

        JSONObject result = new JSONObject(true);
        result.put("valid", errors.isEmpty());
        result.put("fieldVars", fieldVars);
        result.put("errors", errors);
        result.put("warnings", warnings);
        result.put("cleanFormula", clearFormula);
        result.put("useCode", useCode);
        return result;
    }

    /**
     * 校验已清洗公式的 Aviator 语法。`{字段名}`/`{^字段名}` 为 RB 特有语法，须先替换为裸字段名
     *
     * @param cleanedFormula
     * @return
     */
    public static boolean validateFormulaSyntax(String cleanedFormula) {
        if (cleanedFormula == null) return false;

        String checkFormula = cleanedFormula;
        for (String var : ContentWithFieldVars.matchsVars(cleanedFormula)) {
            String fieldName = var.startsWith("^") ? var.substring(1) : var;
            checkFormula = checkFormula.replace("{" + var + "}", fieldName);
        }
        return AviatorUtils.validate(checkFormula);
    }

    // ----------------------------------------------------------------
    // help
    // ----------------------------------------------------------------

    private Object help() {
        JSONObject doc = new JSONObject(true);

        JSONObject vars = new JSONObject(true);
        vars.put("{fieldName}", "引用源实体字段，执行时替换为真实值。如 {amount}、{refField.subField}(v4.0+点连接)");
        vars.put("{^fieldName}", "引用目标实体字段（仅字段更新 FIELDWRITEBACK），^ 前缀标识目标记录字段");
        vars.put("不支持的占位符", "{ID}、{NOW}、{CURRENT} 仅用于通知等文本内容，计算公式中不支持。公式里取当前时间用 CURRENTDATE()，取主键直接用真实主键字段名");
        vars.put("引号内变量", "\"{fieldName}\" 或 '{fieldName}'，此时字段值按文本处理（forceUseQuote）");
        doc.put("fieldVariables", vars);

        JSONObject modes = new JSONObject(true);
        modes.put("simple", "简单公式: {amount} + {tax} * 0.1");
        modes.put("date", "日期公式: {startDate} + 1 (加1天), {endDate} - {startDate} (天数差)");
        modes.put("function", "函数公式: DATEDIFF({startDate}, {endDate}, \"D\")");
        modes.put("advancedCode", "高级公式(AviatorScript多语句): 用 {{{{ }}}} 包裹, 如 {{{{ let x = {fieldA}; return x * 2; }}}}");
        modes.put("dataValidate", "数据校验公式: 返回布尔值, 如 {amount} > 0 && {quantity} <= {maxQty}");
        doc.put("formulaModes", modes);

        JSONObject scenarios = new JSONObject(true);
        scenarios.put("FIELDWRITEBACK", "字段更新: sourceField 存储公式, updateMode=FORMULA");
        scenarios.put("FIELDAGGREGATION", "字段聚合: sourceFormula 存储公式, calcMode=FORMULA");
        scenarios.put("DATAVALIDATE", "数据校验: validateFormula 存储公式, validateMode=2");
        scenarios.put("RecordTransform", "记录转换: 字段映射中使用公式");
        doc.put("scenarios", scenarios);

        JSONObject varValues = new JSONObject(true);
        varValues.put("NUMBER/DECIMAL", "null 时置 0，参与运算时使用 BigDecimal 高精度");
        varValues.put("DATE/DATETIME", "转为 UTC 时间字符串格式");
        varValues.put("REFERENCE", "转为 ID 字符串");
        varValues.put("STATE", "转为选项标签文本");
        varValues.put("MULTISELECT/TAG/N2NREFERENCE", "转为文本（兼容 TEXT 类型）");
        varValues.put("REFERENCE_LIST", "保持 null（特殊处理，不参与运算）");
        doc.put("fieldVarValueRules", varValues);

        JSONObject tips = new JSONObject(true);
        tips.put("step1", "1. 用 BuildAviatorFormula(action=list-functions) 查阅可用函数");
        tips.put("step2", "2. 用 ListEntities(name=实体名) 获取实体字段名（区分大小写）");
        tips.put("step3", "3. 编写公式，字段变量用 {字段名} 格式");
        tips.put("step4", "4. 用 BuildAviatorFormula(action=validate, entity=实体名, formula=公式) 校验");
        tips.put("step5", "5. 校验通过后将公式放入 BuildTrigger 的 actionContent 中");
        doc.put("workflow", tips);

        return doc;
    }

    // ----------------------------------------------------------------
    // build
    // ----------------------------------------------------------------

    private Object build(JSONObject args) {
        String entityName = args.getString("entity");
        if (StringUtils.isBlank(entityName)) {
            throw new KnownToolException("entity 不能为空（build 动作需要实体上下文）");
        }
        Entity entity = ToolHelper.resolveEntity(entityName);
        if (entity == null) {
            throw new KnownToolException("未知实体: " + entityName + ToolHelper.suggestEntity(entityName));
        }

        String description = args.getString("description");
        if (StringUtils.isBlank(description)) {
            throw new KnownToolException("description 不能为空（build 动作需要自然语言描述公式意图）");
        }

        String targetFieldType = args.getString("targetFieldType");
        String context = args.getString("context");

        // 数据校验公式返回布尔值，不按目标类型过滤字段
        if ("data-validate".equals(context)) {
            targetFieldType = null;
        }

        // 1. 获取相关字段
        JSONArray relevantFields = buildRelevantFields(entity, targetFieldType);

        // 2. 关键词匹配函数
        JSONArray matchedFunctions = matchFunctionsByKeywords(description);

        // 3. 生成模板
        JSONArray templates = buildTemplates(description, entity, targetFieldType, context);

        // 4. 场景提示
        JSONArray tips = buildContextTips(context);

        JSONObject result = new JSONObject(true);
        result.put("entity", entity.getName());
        result.put("entityLabel", EasyMetaFactory.getLabel(entity));
        result.put("description", description);
        result.put("relevantFields", relevantFields);
        result.put("matchedFunctions", matchedFunctions);
        result.put("templates", templates);
        result.put("tips", tips);

        // 命中高危函数时需在组装公式前告知风险
        JSONArray securityNotices = new JSONArray();
        for (Object o : matchedFunctions) {
            String funcName = ((JSONObject) o).getString("name");
            String risk = FUNCTION_RISKS.get(funcName);
            if (risk != null) securityNotices.add(funcName + ": " + risk);
        }
        if (!securityNotices.isEmpty()) {
            result.put("securityNotice", securityNotices);
        }

        result.put("message", "请根据以上字段、函数和模板组装公式，完成后用 BuildAviatorFormula(action=validate) 校验语法和字段变量");
        return result;
    }

    private JSONArray buildRelevantFields(Entity entity, String targetFieldType) {
        JSONArray fields = new JSONArray();
        Field[] allFields = MetadataSorter.sortFields(entity);
        for (Field field : allFields) {
            DisplayType dt = EasyMetaFactory.getDisplayType(field);
            // 按目标类型过滤
            if (StringUtils.isNotBlank(targetFieldType)) {
                if (!isFieldTypeCompatible(dt, targetFieldType)) continue;
            }
            JSONObject f = new JSONObject(true);
            f.put("name", field.getName());
            f.put("label", EasyMetaFactory.getLabel(field));
            f.put("type", dt.name());
            fields.add(f);
        }
        // 补充主键
        JSONObject pk = new JSONObject(true);
        pk.put("name", entity.getPrimaryField().getName());
        pk.put("label", EasyMetaFactory.getLabel(entity.getPrimaryField()));
        pk.put("type", "PRIMARY");
        fields.add(0, pk);
        return fields;
    }

    private boolean isFieldTypeCompatible(DisplayType dt, String targetFieldType) {
        if (targetFieldType == null) return true;
        switch (targetFieldType) {
            case "NUMBER":
            case "DECIMAL":
                return dt == DisplayType.NUMBER || dt == DisplayType.DECIMAL;
            case "DATE":
                return dt == DisplayType.DATE || dt == DisplayType.DATETIME;
            case "DATETIME":
                return dt == DisplayType.DATETIME || dt == DisplayType.DATE;
            case "TEXT":
                return dt == DisplayType.TEXT || dt == DisplayType.NTEXT
                        || dt == DisplayType.REFERENCE || dt == DisplayType.STATE
                        || dt == DisplayType.PICKLIST || dt == DisplayType.EMAIL
                        || dt == DisplayType.PHONE || dt == DisplayType.URL;
            case "BOOLEAN":
                return true;  // 布尔公式可引用任意类型字段
            default:
                return true;
        }
    }

    private JSONArray matchFunctionsByKeywords(String description) {
        boolean rbvAttached = License.isRbvAttached();
        String descLower = description.toLowerCase();
        JSONArray matched = new JSONArray();

        for (String[] kw : BUILD_KEYWORDS) {
            String funcName = kw[0];
            if (!rbvAttached && COMMERCIAL_FUNCTIONS.contains(funcName)) continue;
            String[] keywords = kw[1].split(",");
            for (String keyword : keywords) {
                if (descLower.contains(keyword.trim().toLowerCase())) {
                    JSONObject m = new JSONObject(true);
                    m.put("name", funcName);
                    m.put("matchedKeyword", keyword);
                    // 补充 usage
                    String usage = findUsage(funcName);
                    if (usage != null) m.put("usage", usage);
                    matched.add(m);
                    break;  // 每个函数只匹配一次
                }
            }
        }

        // 检测算术运算关键词
        if (descLower.contains("加") || descLower.contains("求和") || descLower.contains("sum") || descLower.contains("总计")) {
            matched.add(addArithTemplate("+", "加法/求和"));
        }
        if (descLower.contains("减") || descLower.contains("差") || descLower.contains("subtract")) {
            matched.add(addArithTemplate("-", "减法/差值"));
        }
        if (descLower.contains("乘") || descLower.contains("积") || descLower.contains("multiply")) {
            matched.add(addArithTemplate("*", "乘法"));
        }
        if (descLower.contains("除") || descLower.contains("平均") || descLower.contains("divide") || descLower.contains("avg")) {
            matched.add(addArithTemplate("/", "除法/平均"));
        }

        return matched;
    }

    private JSONObject addArithTemplate(String op, String desc) {
        JSONObject m = new JSONObject(true);
        m.put("name", "ARITHMETIC_" + op);
        m.put("matchedKeyword", desc);
        m.put("usage", "{fieldA} " + op + " {fieldB}");
        return m;
    }

    private String findUsage(String funcName) {
        for (String[] desc : FUNCTIONS) {
            if (desc[0].equals(funcName)) return desc[1];
        }
        return null;
    }

    private JSONArray buildTemplates(String description, Entity entity, String targetFieldType, String context) {
        JSONArray templates = new JSONArray();
        String descLower = description.toLowerCase();

        // 数据校验公式必须返回布尔值
        if ("data-validate".equals(context)) {
            templates.add(makeTemplate("{fieldA} > {fieldB}", "比较两个字段大小"));
            templates.add(makeTemplate("{field} > 0 && {field} <= {maxField}", "字段值在指定范围内"));
            templates.add(makeTemplate("!ISNULL({field})", "字段不能为空"));
            templates.add(makeTemplate("ISEQUALS({fieldA}, {fieldB})", "两个字段值相等"));
            return templates;
        }

        // 日期差模板
        if (containsAny(descLower, "日期差", "天数", "小时差", "相差", "间隔", "diff")) {
            templates.add(makeTemplate("DATEDIFF({dateField1}, {dateField2}, \"D\")", "计算两个日期字段的天数差，单位可选 D(天)/H(时)/M(月)/Y(年)"));
        }
        // 日期加减模板
        if (containsAny(descLower, "日期加", "加天", "加月", "加年", "dateadd")) {
            templates.add(makeTemplate("DATEADD({dateField}, 1, \"D\")", "日期字段加1天，单位可选 D/H/M/Y"));
        }
        // 空值默认模板
        if (containsAny(descLower, "为空", "默认", "空值", "null", "default")) {
            templates.add(makeTemplate("IFNULL({field}, 0)", "字段为空时使用默认值0"));
        }
        // 相等判断
        if (containsAny(descLower, "相等", "等于", "equals")) {
            templates.add(makeTemplate("ISEQUALS({fieldA}, {fieldB})", "判断两个字段值是否相等"));
        }
        // 中文金额
        if (containsAny(descLower, "中文金额", "大写", "人民币", "yuan")) {
            templates.add(makeTemplate("CHINESEYUAN({amountField})", "数字转中文大写金额"));
        }
        // 求和
        if (containsAny(descLower, "加", "求和", "sum", "总计")) {
            templates.add(makeTemplate("{fieldA} + {fieldB}", "两个字段求和"));
        }
        // 减法
        if (containsAny(descLower, "减", "差", "subtract")) {
            templates.add(makeTemplate("{fieldA} - {fieldB}", "两个字段求差"));
        }
        // 乘法
        if (containsAny(descLower, "乘", "积", "multiply")) {
            templates.add(makeTemplate("{fieldA} * {fieldB}", "两个字段相乘"));
        }
        // 除法
        if (containsAny(descLower, "除", "平均", "divide", "avg")) {
            templates.add(makeTemplate("{fieldA} / {fieldB}", "两个字段相除"));
            templates.add(makeTemplate("({fieldA} + {fieldB}) / 2", "两个字段平均值"));
        }
        // 条件判断
        if (containsAny(descLower, "如果", "条件", "when", "if", "判断")) {
            templates.add(makeTemplate("{field} > 0 ? {field} : 0", "条件表达式：字段大于0时取原值，否则取0"));
        }
        // 高级公式模板
        if (containsAny(descLower, "多语句", "脚本", "逻辑", "变量", "复杂")) {
            templates.add(makeTemplate("{{{{ let x = {fieldA}; let y = {fieldB}; return x * y + 1; }}}}", "高级公式（AviatorScript多语句），用 {{{{ }}}} 包裹"));
        }

        // 默认模板
        if (templates.isEmpty()) {
            templates.add(makeTemplate("{fieldA} + {fieldB}", "基本算术运算模板"));
            templates.add(makeTemplate("IFNULL({field}, 0)", "空值处理模板"));
        }

        return templates;
    }

    private JSONObject makeTemplate(String template, String description) {
        JSONObject t = new JSONObject(true);
        t.put("template", template);
        t.put("description", description);
        return t;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw.trim().toLowerCase())) return true;
        }
        return false;
    }

    private JSONArray buildContextTips(String context) {
        JSONArray tips = new JSONArray();
        if (context == null) return tips;

        switch (context) {
            case "field-writeback":
                tips.add("字段更新公式存储在 sourceField 中，updateMode 设为 FORMULA");
                tips.add("可用 {^fieldName} 引用目标记录字段（仅此场景支持）");
                tips.add("高级公式用 {{{{ }}}} 包裹，内部为 AviatorScript 多语句");
                break;
            case "field-aggregation":
                tips.add("字段聚合公式存储在 sourceFormula 中，calcMode 设为 FORMULA");
                tips.add("字段变量引用的是被聚合的源实体字段");
                tips.add("高级公式用 {{{{ }}}} 包裹");
                break;
            case "data-validate":
                tips.add("数据校验公式存储在 validateFormula 中，validateMode 设为 2");
                tips.add("公式必须返回布尔值：true=校验通过，false=校验失败");
                tips.add("不需要用 {{{{ }}}} 包裹，直接书写表达式");
                break;
            case "record-transform":
                tips.add("记录转换公式在字段映射中使用");
                tips.add("字段变量引用的是源实体字段");
                break;
            default:
                break;
        }
        return tips;
    }
}
