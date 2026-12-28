/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.utils;

import cn.devezhao.commons.ObjectUtils;
import com.rebuild.core.support.CommandArgs;
import es.moki.ratelimitj.core.limiter.request.RequestLimitRule;
import es.moki.ratelimitj.core.limiter.request.RequestRateLimiter;
import es.moki.ratelimitj.inmemory.request.InMemorySlidingWindowRequestRateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.Assert;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * 统一限流规则
 *
 * @author ZHAO
 * @since 2020/4/29
 */
@Slf4j
public class RateLimiters {

    // --

    // 无规则时的不限流实例
    private static final RequestRateLimiter NO_LIMITS = new RequestRateLimiter() {
        @Override
        public boolean overLimitWhenIncremented(String key) {
            return false;
        }
        @Override
        public boolean overLimitWhenIncremented(String key, int weight) {
            return false;
        }
        @Override
        public boolean geLimitWhenIncremented(String key) {
            return false;
        }
        @Override
        public boolean geLimitWhenIncremented(String key, int weight) {
            return false;
        }
        @Override
        public boolean resetLimit(String key) {
            return false;
        }
    };

    // 限流系数，0 关闭限流；>=1 放宽 N 倍
    private static int factor() {
        String s = CommandArgs.getString(CommandArgs._RateLimitersFactor);
        int f = s == null ? 1 : ObjectUtils.toInt(s, 1);
        return f < 0 ? 1 : f;
    }

    // --

    // 登录 Token（基于用户）
    public static final RequestRateLimiter LOGIN_TOKEN_4USER = createRateLimiter(
            new int[]{60, 600, 3600}, new int[]{5, 15, 30});
    // 注册验证码（基于邮箱）
    public static final RequestRateLimiter SIGNUP_4EMAIL = createRateLimiter(
            new int[]{60, 600, 3600}, new int[]{2, 6, 12});
    // 注册验证码（基于 IP）
    public static final RequestRateLimiter SIGNUP_4IP = createRateLimiter(
            new int[]{60, 600, 3600}, new int[]{20, 60, 120});

    // API 网关（基于 IP）
    public static final RequestRateLimiter API_GATEWAY_4IP = createRateLimiter(
            new int[]{60, 3600}, new int[]{1000, 18000});

    // 外部门户表单（基于 IP）
    public static final RequestRateLimiter EXTFORM_4IP = createRateLimiter(
            new int[]{60, 3600}, new int[]{20, 200});

    // 公开页访问密码（基于 IP）。阈值严于表单，防暴力猜解
    public static final RequestRateLimiter PUB_AUTH_4IP = createRateLimiter(
            new int[]{60, 3600}, new int[]{5, 30});

    // 公开对话（基于 IP）。按正常对话频率放宽（含刷新时的状态轮询）
    public static final RequestRateLimiter PUB_CHAT_4IP = createRateLimiter(
            new int[]{60, 3600}, new int[]{60, 1200});

    // --

    /**
     * @param seconds
     * @param limits
     * @return
     */
    public static RequestRateLimiter createRateLimiter(int[] seconds, int[] limits) {
        Assert.isTrue(seconds.length == limits.length, "Rule pair does not match");
        int factor = factor();
        if (factor == 0) return NO_LIMITS;

        Set<RequestLimitRule> rules = new HashSet<>();
        for (int i = 0; i < seconds.length; i++) {
            long limit = Math.min(Integer.MAX_VALUE, (long) limits[i] * factor);
            rules.add(RequestLimitRule.of(Duration.ofSeconds(seconds[i]), limit));
        }
        return rules.isEmpty() ? NO_LIMITS : new InMemorySlidingWindowRequestRateLimiter(rules);
    }

    /**
     * @param m 每分钟次数
     * @param h 每小时次数
     * @param d 每日次数
     * @return
     */
    public static RequestRateLimiter createRateLimiter(Integer m, Integer h, Integer d) {
        int factor = factor();
        if (factor == 0) return NO_LIMITS;

        Set<RequestLimitRule> rules = new HashSet<>();
        if (m != null && m > 0) rules.add(RequestLimitRule.of(Duration.ofSeconds(60), (long) m * factor));
        if (h != null && h > 0) rules.add(RequestLimitRule.of(Duration.ofHours(1), (long) h * factor));
        if (d != null && d > 0) rules.add(RequestLimitRule.of(Duration.ofDays(1), (long) d * factor));

        return rules.isEmpty() ? NO_LIMITS : new InMemorySlidingWindowRequestRateLimiter(rules);
    }
}
