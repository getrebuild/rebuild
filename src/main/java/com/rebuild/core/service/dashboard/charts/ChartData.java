/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.dashboard.charts;

import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.Query;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.DefinedException;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyField;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.metadata.impl.EasyFieldConfigProps;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.query.AdvFilterParser;
import com.rebuild.core.service.query.ParseHelper;
import com.rebuild.core.service.trigger.aviator.AviatorUtils;
import com.rebuild.core.support.SetUser;
import com.rebuild.core.support.general.FieldValueHelper;
import com.rebuild.core.support.general.QueryParser;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.ArrayUtils;
import org.apache.commons.lang.StringUtils;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.rebuild.core.metadata.EntityHelper.AutoId;
import static com.rebuild.core.metadata.EntityHelper.CreatedOn;
import static com.rebuild.core.metadata.EntityHelper.OwningDept;
import static com.rebuild.core.metadata.EntityHelper.OwningUser;

/**
 * 图表数据
 *
 * @author devezhao
 * @since 12/14/2018
 */
@Slf4j
public abstract class ChartData extends SetUser implements ChartSpec {

    protected JSONObject config;

    private boolean fromPreview = false;
    // 额外的图表参数
    private Map<String, Object> extraParams;

    /**
     * @param config
     */
    protected ChartData(JSONObject config) {
        this.config = config;
    }

    /**
     * @return
     */
    public Map<String, Object> getExtraParams() {
        return extraParams == null ? Collections.emptyMap() : extraParams;
    }

    /**
     * @param extraParams
     * @return
     */
    public ChartData setExtraParams(Map<String, Object> extraParams) {
        this.extraParams = extraParams;
        return this;
    }

    /**
     * 预览模式
     *
     * @return
     */
    protected boolean isFromPreview() {
        return fromPreview;
    }

    /**
     * 源实体
     *
     * @return
     */
    public Entity getSourceEntity() {
        String e = config.getString("entity");
        return MetadataHelper.getEntity(e);
    }

    /**
     * 标题
     *
     * @return
     */
    public String getTitle() {
        return StringUtils.defaultIfBlank(config.getString("title"), "未命名图表");
    }

    /**
     * 维度轴
     *
     * @return
     */
    public Dimension[] getDimensions() {
        JSONArray items = config.getJSONObject("axis").getJSONArray("dimension");
        if (items == null || items.isEmpty()) {
            return new Dimension[0];
        }

        List<Dimension> list = new ArrayList<>();
        for (Object o : items) {
            JSONObject item = (JSONObject) o;
            Field[] validFields = getValidFields(item);
            Dimension dim = new Dimension(
                    item.getString("fkey"),
                    validFields[0], getFormatSort(item), getFormatCalc(item),
                    item.getString("label"),
                    validFields[1]);
            list.add(dim);
        }
        return list.toArray(new Dimension[0]);
    }

    /**
     * 数值轴
     *
     * @return
     */
    public Numerical[] getNumericals() {
        JSONArray items = config.getJSONObject("axis").getJSONArray("numerical");
        if (items == null || items.isEmpty()) {
            return new Numerical[0];
        }

        List<Numerical> list = new ArrayList<>();
        for (Object o : items) {
            JSONObject item = (JSONObject) o;
            Field[] validFields = getValidFields(item);
            Numerical num = new Numerical(
                    item.getString("fkey"),
                    validFields[0], getFormatSort(item), getFormatCalc(item),
                    item.getString("label"),
                    item.getInteger("scale"),
                    item.getInteger("unit"),
                    item.getString("color"),
                    item.getString("formula"),
                    item.getJSONObject("filter"),
                    validFields[1]);
            list.add(num);
        }
        return list.toArray(new Numerical[0]);
    }

    /**
     * @param item
     * @return
     * @see MetadataHelper#getLastJoinField(Entity, String)
     */
    private Field[] getValidFields(JSONObject item) {
        String fieldName = item.getString("field");
        if (MetadataHelper.getLastJoinField(getSourceEntity(), fieldName) == null) {
            throw new DefinedException(Language.L("字段 [%s] 已不存在，请调整图表配置", fieldName.toUpperCase()));
        }

        Field[] fields = new Field[2];
        String[] fieldNames = fieldName.split("\\.");

        if (fieldNames.length > 1) {
            fields[1] = getSourceEntity().getField(fieldNames[0]);
            fields[0] = fields[1].getReferenceEntity().getField(fieldNames[1]);
        } else {
            fields[0] = getSourceEntity().getField(fieldNames[0]);
        }
        return fields;
    }

    /**
     * @param item
     * @return
     */
    private FormatSort getFormatSort(JSONObject item) {
        if (StringUtils.isNotBlank(item.getString("sort"))) {
            return FormatSort.valueOf(item.getString("sort"));
        }
        return FormatSort.NONE;
    }

    /**
     * @param item
     * @return
     */
    private FormatCalc getFormatCalc(JSONObject item) {
        if (StringUtils.isNotBlank(item.getString("calc"))) {
            return FormatCalc.valueOf(item.getString("calc"));
        }
        return FormatCalc.NONE;
    }

    /**
     * 获取过滤 SQL
     *
     * @param withNumericalFilter
     * @return
     */
    protected String getFilterSql(Numerical withNumericalFilter) {
        String filterSql = getFilterSql();
        if (withNumericalFilter != null && withNumericalFilter.getFilter() != null) {
            String filter = new AdvFilterParser(withNumericalFilter.getFilter()).toSqlWhere();
            if (filter != null) filterSql = String.format("((%s) and (%s))", filterSql, filter);
        }
        return filterSql;
    }

    /**
     * 获取过滤 SQL
     *
     * @return
     */
    protected String getFilterSql() {
        List<String> filtersAnd = new ArrayList<>();

        // 限制预览数据量
        if (isFromPreview() && getSourceEntity().containsField(AutoId)) {
            String maxAidSql = String.format("select max(autoId) from %s", getSourceEntity().getName());
            Object[] o = Application.createQueryNoFilter(maxAidSql).unique();
            long maxAid = ObjectUtils.toLong(o[0]);
            if (maxAid > 100000) {
                String previewFilter = String.format("(%s >= %d)", AutoId, Math.max(maxAid - 5000, 0));
                filtersAnd.add(previewFilter);
            }
        }

        JSONObject filterExpr = config.getJSONObject("filter");
        // v4.2 前端过滤优先
        JSONObject params = (JSONObject) getExtraParams().get("extconfig");
        if (params != null && params.get("chart_filter") != null) {
            filterExpr = params.getJSONObject("chart_filter");
            // 从列表查询
            if ("LIST".equalsIgnoreCase(filterExpr.getString("filter_type"))) {
                String s = new QueryParser(filterExpr).toFilterSql();
                if (s != null) filtersAnd.add(s);
            } else if (ParseHelper.validAdvFilter(filterExpr)) {
                String s = new AdvFilterParser(filterExpr).toSqlWhere();
                if (s != null) filtersAnd.add(s);
            } else {
                log.warn("Invalid `chart_filter` : {}", filterExpr);
            }
        } else if (ParseHelper.validAdvFilter(filterExpr)) {
            String s = new AdvFilterParser(filterExpr).toSqlWhere();
            if (s != null) filtersAnd.add(s);
        }

        // 明细
        Field dtmField = getSourceEntity().getMainEntity() != null
                ? MetadataHelper.getDetailToMainField(getSourceEntity()) : null;

        // v4.2 仪表盘全局过滤
        if (params != null && params.get("dash_filter_user") != null) {
            String s = parseGlobalFilter42(params.get("dash_filter_user"), OwningUser, dtmField);
            if (s != null) filtersAnd.add(s);
        }
        if (params != null && params.get("dash_filter_date") != null) {
            String s = parseGlobalFilter42(params.get("dash_filter_date"), CreatedOn, dtmField);
            if (s != null) filtersAnd.add(s);
        }
        if (params != null && params.get("dash_filter_custom") != null) {
            JSONObject custom = params.getJSONObject("dash_filter_custom");
            if (ParseHelper.validAdvFilter(custom)) {
                String customName = custom.getString("entity");
                if ("SystemCommon".equals(customName)) {
                    custom.put("entity", getSourceEntity().getName());

                    // fix:4.4.2 明细的所属用户/部门要使用父级的
                    if (dtmField != null) {
                        String customStr = custom.toString();
                        customStr = customStr.replace(OwningDept, dtmField.getName() + ".owningDept");
                        customStr = customStr.replace(OwningUser, dtmField.getName() + ".owningUser");
                        custom = JSON.parseObject(customStr);
                    }

                } else if (getSourceEntity().getName().equals(customName)) {
                    // 相等才能使用
                } else {
                    custom = null;
                }

                String s = custom == null ? null : new AdvFilterParser(custom).toSqlWhere();
                if (s != null) filtersAnd.add(s);
            }
        }

        if (filtersAnd.isEmpty()) return "(1=1)";
        return String.format("( %s )", String.join(" and ", filtersAnd));
    }

    /**
     * 全局过滤
     *
     * @param value
     * @param fieldDefault
     * @param dtmField
     * @return
     */
    private String parseGlobalFilter42(Object value, String fieldDefault, Field dtmField) {
        JSONObject filterItem = JSONUtils.toJSONObject(
                new String[]{"field", "op"},
                new Object[]{fieldDefault, value});

        if (ParseHelper.SFD.equals(value)) filterItem.put("field", OwningDept);

        // fix:4.4.4 明细的
        if (dtmField != null) filterItem.put("field", dtmField.getName() + "." + filterItem.getString("field"));

        JSONObject filter = JSONUtils.toJSONObject(
                new String[]{"entity", "items"},
                new Object[]{getSourceEntity().getName(), new JSONObject[]{filterItem}});
        return new AdvFilterParser(filter).toSqlWhere();
    }

    /**
     * 获取排序 SQL
     *
     * @return
     */
    protected String getSortSql() {
        Set<String> sorts = new LinkedHashSet<>();
        for (Axis dim : getDimensions()) {
            FormatSort fs = dim.getFormatSort();
            if (fs != FormatSort.NONE) {
                sorts.add(dim.getSqlName() + " " + fs.toString().toLowerCase());
            }
        }

        for (Numerical num : getNumericals()) {
            FormatSort fs = num.getFormatSort();
            if (fs != FormatSort.NONE) {
                sorts.add(num.getSqlName() + " " + fs.toString().toLowerCase());
            }
        }

        return sorts.isEmpty() ? null : String.join(", ", sorts);
    }

    /**
     * 格式化数值（无千分位）
     *
     * @param numerical
     * @param value
     * @return
     */
    protected String wrapAxisValue(Numerical numerical, Object value) {
        return wrapAxisValue(numerical, value, false);
    }

    /**
     * @param numerical
     * @param value
     * @param useThousands 使用千分位
     * @return
     */
    protected String wrapAxisValue(Numerical numerical, Object value, boolean useThousands) {
        if (ChartsHelper.isZero(value)) return ChartsHelper.VALUE_ZERO;
        if (ID.isId(value)) value = 1;

        String format = "###";
        if (numerical.getScale() > 0) {
            format = "##0.";
            format = StringUtils.rightPad(format, format.length() + numerical.getScale(), "0");
        }
        if (useThousands) format = "#," + format;

        String n = new DecimalFormat(format).format(value);
        if (useThousands) n = formatAxisValue(numerical, n);
        return n;
    }

    /**
     * @see com.rebuild.core.metadata.easymeta.EasyDecimal#wrapValue(Object)
     */
    private String formatAxisValue(Numerical numerical, String value) {
        String type = getNumericalFlag(numerical);
        if (type == null) return value;
        type = type.split(":")[0];

        if ("%".equals(type)) value += "%";
        else if (type.contains("%s")) value = String.format(type, value);
        else if (!"0".equals(type)) value = type + " " + value;
        return value;
    }

    /**
     * @param numerical
     * @return returns FLAG:UNIT
     * @see com.rebuild.core.metadata.easymeta.EasyDecimal#wrapValue(Object)
     */
    protected String getNumericalFlag(Numerical numerical) {
        String type = null;
        EasyField easyField = EasyMetaFactory.valueOf(numerical.getField());
        if (easyField.getDisplayType() == DisplayType.DECIMAL) {
            type = easyField.getExtraAttr(EasyFieldConfigProps.DECIMAL_TYPE);
        }
        return StringUtils.defaultIfBlank(type, "0") + ":" + numerical.getUnit();
    }

    /**
     * 获取纬度标签
     *
     * @param dimension
     * @param value
     * @return
     */
    protected String wrapAxisValue(Dimension dimension, Object value) {
        return wrapAxisValue(dimension, value, Boolean.FALSE);
    }

    /**
     * 获取纬度标签
     *
     * @param dimension
     * @param value
     * @param useRefLink 使用链接
     * @return
     */
    protected String wrapAxisValue(Dimension dimension, Object value, boolean useRefLink) {
        if (value == null || value == ChartsHelper.VALUE_NONE) {
            return ChartsHelper.VALUE_NONE;
        }

        EasyField axisField = EasyMetaFactory.valueOf(dimension.getField());
        DisplayType axisType = axisField.getDisplayType();

        String label;
        if (axisType == DisplayType.REFERENCE
                || axisType == DisplayType.CLASSIFICATION
                || axisType == DisplayType.BOOL
                || axisType == DisplayType.PICKLIST
                || axisType == DisplayType.STATE) {
            label = (String) FieldValueHelper.wrapFieldValue(value, axisField, true);
            label = CommonsUtils.escapeHtml(label);

            if (useRefLink && axisType == DisplayType.REFERENCE
                    && ID.valueOf(value.toString()).getEntityCode() > 100) {
                label = String.format("<a href='/app/redirect?id=%s&type=newtab'>%s</a>", value, label);
            }

        } else {
            label = value.toString();
            label = CommonsUtils.escapeHtml(label);
        }
        return label;
    }

    /**
     * 构建数据
     *
     * @param fromPreview
     * @return
     */
    public JSON build(boolean fromPreview) {
        this.fromPreview = fromPreview;
        try {
            return this.build();
        } finally {
            this.fromPreview = false;
        }
    }

    /**
     * 创建查询。会自动处理权限选项
     *
     * @param sql
     * @return
     * @see #isIgnorePrivileges()
     */
    protected Query createQuery(String sql) {
        if (this.fromPreview) {
            return Application.createQuery(sql, this.getUser());
        }

        if (isIgnorePrivileges()) {
            return Application.createQuery(sql, UserService.SYSTEM_USER);
        }
        return Application.createQuery(sql, this.getUser());
    }

    /**
     * 是否忽略权限
     *
     * @return
     */
    protected boolean isIgnorePrivileges() {
        // 使用全部数据
        JSONObject option = config.getJSONObject("option");
        if (option == null || !option.getBooleanValue("noPrivileges")) {
            return false;
        }

        // 管理员创建的才能使用全部数据
        String co = config.getString("chartOwning");
        ID chartOwning = ID.isId(co) ? ID.valueOf(co) : null;
        return chartOwning != null && UserHelper.isAdmin(chartOwning);
    }

    /**
     * 1D [1-9]N
     *
     * @param dim
     * @param nums
     * @param withFilter
     * @return
     */
    protected String buildSql(Dimension dim, Numerical[] nums, boolean withFilter) {
        List<String> numSqlItems = new ArrayList<>();
        for (Numerical num : nums) {
            numSqlItems.add(num.getSqlName());
        }

        String sql = "select {0},{1} from {2} where {3} group by {0}";
        sql = MessageFormat.format(sql,
                dim.getSqlName(),
                StringUtils.join(numSqlItems, ", "),
                getSourceEntity().getName(), getFilterSql(withFilter ? nums[0] : null));
        return appendSqlSort(sql);
    }

    /**
     * [1-9]D 1N
     *
     * @param dims
     * @param num
     * @param withFilter
     * @return
     */
    protected String buildSql(Dimension[] dims, Numerical num, boolean withFilter) {
        List<String> dimSqlItems = new ArrayList<>();
        for (Dimension dim : dims) {
            dimSqlItems.add(dim.getSqlName());
        }

        String sql = "select {0},{1} from {2} where {3} group by {0}";
        String where = getFilterSql(withFilter ? num : null);
        sql = MessageFormat.format(sql,
                StringUtils.join(dimSqlItems, ", "),
                num.getSqlName(),
                getSourceEntity().getName(),
                where);
        return appendSqlSort(sql);
    }

    /**
     * 1D 1N
     *
     * @param dim
     * @param num
     * @param withFilter
     * @return
     */
    protected String buildSql(Dimension dim, Numerical num, boolean withFilter) {
        String sql = "select {0},{1} from {2} where {3} group by {0}";
        String where = getFilterSql(withFilter ? num : null);

        sql = MessageFormat.format(sql,
                dim.getSqlName(),
                num.getSqlName(),
                getSourceEntity().getName(), where);
        return appendSqlSort(sql);
    }

    /**
     * @param num
     * @param withFilter
     * @return
     */
    protected String buildSql(Numerical num, boolean withFilter) {
        String sql = "select {0} from {1} where {2}";
        String where = getFilterSql(withFilter ? num : null);

        sql = MessageFormat.format(sql, num.getSqlName(), getSourceEntity().getName(), where);
        return appendSqlSort(sql);
    }

    /**
     * 添加排序 SQL
     *
     * @param sql
     * @return
     */
    protected String appendSqlSort(String sql) {
        String sorts = getSortSql();
        if (sorts != null) sql += " order by " + sorts;
        return sql;
    }

    /**
     * 明细数据平均值
     *
     * @param num
     * @return 非数值字段或公式列返回 null
     */
    protected Double getDetailAvg(Numerical num) {
        return getDetailAvg(num, num);
    }

    /**
     * 明细数据平均值，使用指定数值轴的过滤条件
     *
     * @param num
     * @param withFilterNum
     * @return
     */
    protected Double getDetailAvg(Numerical num, Numerical withFilterNum) {
        if (num.getFormatFormula() != null) return null;

        DisplayType dt = EasyMetaFactory.getDisplayType(num.getField());
        if (dt != DisplayType.NUMBER && dt != DisplayType.DECIMAL) return null;

        String sql = MessageFormat.format("select avg({0}) from {1} where {2}",
                num.getFieldSqlName(), getSourceEntity().getName(), getFilterSql(withFilterNum));
        Object[] res = createQuery(sql).unique();
        if (res == null || res[0] == null) return null;
        return ObjectUtils.toDouble(res[0]);
    }

    /**
     * @param nums
     * @return
     * @see Numerical#getFilter()
     */
    protected boolean hasNumericalFilter(Numerical[] nums) {
        for (Numerical num : nums) {
            if (num.getFilter() != null) return true;
        }
        return false;
    }

    /**
     * @param axisValues
     * @param indexAndSize
     * @param useComparison
     * @return
     */
    protected Object[][] mergeAxisEntry2Data(List<AxisEntry> axisValues, int indexAndSize, boolean useComparison) {
        if (useComparison) {
            // 1.同组合并
            List<AxisEntry[]> merged = new ArrayList<>();
            for (int i = 0; i < indexAndSize; i++) {
                int irow = 0;
                for (AxisEntry e : axisValues) {
                    if (e.getIndex() == i) {
                        AxisEntry[] ee = null;
                        try {
                            ee = merged.get(irow++);
                        } catch (IndexOutOfBoundsException ignored){}
                        if (ee == null) {
                            ee = new AxisEntry[indexAndSize];
                            merged.add(ee);
                        }
                        ee[i] = e;
                    }
                }
            }

            // 2.数据合并
            List<Object[]> dataRawList = new ArrayList<>();
            String nullLang = Language.L("无");
            for (AxisEntry[] group : merged) {
                List<String> keyName = new ArrayList<>();
                for (AxisEntry e : group) {
                    if (e == null || e.getKeyRaw() == null || e.getKeyRaw()[0] == null) keyName.add(nullLang);
                    else keyName.add(e.getKeyRaw()[0].toString());
                }

                Object[] d = new Object[indexAndSize + 1];
                d[0] = StringUtils.join(keyName, " - ");
                for (int i = 0; i < group.length; i++) {
                    d[i + 1] = group[i] == null ? 0 : group[i].getValue();
                }
                dataRawList.add(d);
            }

            return dataRawList.toArray(new Object[0][]);
        }

        // 1.同组合并
        Map<String, AxisEntry[]> merged = new LinkedHashMap<>();
        for (AxisEntry e : axisValues) {
            AxisEntry[] eee = merged.computeIfAbsent(e.getKey(), k -> new AxisEntry[indexAndSize]);
            eee[e.getIndex()] = e;
        }

        // 2.数据合并
        int startIndex = getDimensions().length;
        List<Object[]> dataRawList = new ArrayList<>();
        for (AxisEntry[] group : merged.values()) {
            AxisEntry keyItem = group[0];
            for (AxisEntry item : group) {
                if (keyItem != null) break;
                keyItem = item;
            }

            Object[] data = keyItem.getKeyRaw();
            data = Arrays.copyOf(data, startIndex + indexAndSize);

            for (AxisEntry item : group) {
                if (item != null) {
                    data[startIndex + item.getIndex()] = item.getValue();
                }
            }
            dataRawList.add(data);
        }

        return dataRawList.toArray(new Object[0][]);
    }

    /**
     * 计算字段
     *
     * @param data
     * @param num
     */
    protected Object[] calcFormula43(Object[] data, Numerical num) {
        if (ArrayUtils.isEmpty(data) || num == null) return data;
        if (num.getFormatFormula() == null) return data;

        Object[][] dataArray = new Object[][]{data};
        Numerical[] nums = new Numerical[]{num};

        this.calcFormula43(dataArray, nums);
        return dataArray[0];
    }

    /**
     * 计算字段
     *
     * @param data
     * @param nums
     */
    protected void calcFormula43(Object[][] data, Numerical[] nums) {
        if (ArrayUtils.isEmpty(data) || ArrayUtils.isEmpty(nums)) return;

        int dimSize = data[0].length - nums.length;
        for (int i = 0; i < nums.length; i++) {
            Numerical num = nums[i];
            String formula = num.getFormatFormula();
            if (StringUtils.isBlank(formula)) continue;

            // 找到变量位置
            Set<String> fieldVars = AviatorUtils.matchsFieldVars(formula, null);
            Map<String, Integer> fieldVarsIndex = new HashMap<>();
            for (String fieldVar : fieldVars) {
                for (int j = 0; j < nums.length; j++) {
                    if (fieldVar.equals(nums[j].getFkey())) {
                        fieldVarsIndex.put(fieldVar, j + dimSize);  // 列索引
                        break;
                    }
                }
            }

            // Clear
            formula = formula
                    .replace("×", "*").replace("÷", "/")
                    .replaceAll("[{}]", "");

            // 处理公式并替换新值
            for (Object[] dataItem : data) {
                Map<String, Object> env = new HashMap<>();
                for (Map.Entry<String, Integer> e : fieldVarsIndex.entrySet()) {
                    Object value = dataItem[e.getValue()];
                    env.put(e.getKey(), BigDecimal.valueOf(ObjectUtils.toDouble(value)));
                }

                try {
                    Object newValue = AviatorUtils.eval(formula, env);
                    dataItem[i + dimSize] = ObjectUtils.toDouble(newValue);
                } catch (Exception ex) {
                    log.warn("Invalid axis formula : {} << {}", formula, env);
                    dataItem[i + dimSize] = 0d;
                }
            }
        }
    }
}
