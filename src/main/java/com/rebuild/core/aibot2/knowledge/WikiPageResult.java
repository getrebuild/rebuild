/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;

/**
 * @author devezhao
 * @since 2026/12/5
 */
@Getter
@Setter
public class WikiPageResult {

    private ID pageId;
    private ID knowledgeId;
    private String knowledgeName;
    private String title;
    private String summary;
    private String content;
    private String keywords;
    private String pageType;
    private String links;
    private double score;
    private String sourceLink;
    private String sourceFile;
    private String sourcePages;

    public WikiPageResult() {}

    public static JSONArray parseLinks(String links) {
        if (StringUtils.isBlank(links)) return new JSONArray();
        try {
            JSONArray arr = JSON.parseArray(links);
            return arr == null ? new JSONArray() : arr;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static JSONArray parsePages(String sourcePages) {
        if (StringUtils.isBlank(sourcePages)) return new JSONArray();
        try {
            JSONArray arr = JSON.parseArray(sourcePages);
            return arr == null ? new JSONArray() : arr;
        } catch (Exception e) {
            return new JSONArray();
        }
    }
}
