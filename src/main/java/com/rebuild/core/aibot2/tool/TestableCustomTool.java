/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSONObject;

/**
 * 支持连接测试的自定义工具类型，由管理端「测试连接」调用
 *
 * @author devezhao
 * @since 2026/12
 */
public interface TestableCustomTool {

    /**
     * @param config 用户配置（已解密密钥）
     * @return null 表示成功，否则返回错误信息
     */
    String testConnection(JSONObject config);
}
