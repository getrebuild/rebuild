/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support;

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

    // 限流系数，<=0 关闭限流；支持小数，>0 时按倍率缩放阈值
    private static double factor() {
        String s = CommandArgs.getString(CommandArgs._RateLimitersFactor);
        if (s == null) return 1d;
        try {
            double f = Double.parseDouble(s.trim());
            if (Double.isNaN(f) || Double.isInfinite(f)) return 1d;
            return f > 0 ? f : 0d;
        } catch (NumberFormatException e) {
            return 1d;
        }
    }

    // --

    // 登录 Token
    public static final RequestRateLimiter LOGIN_TOKEN_4USER = createRateLimiter(5);
    // 注册验证码
    public static final RequestRateLimiter SIGNUP_4EMAIL = createRateLimiter(2);
    // 注册验证码
    public static final RequestRateLimiter SIGNUP_4IP = createRateLimiter(20);
    // 外部门户表单
    public static final RequestRateLimiter EXTFORM_4IP = createRateLimiter(20);
    // 公开页访问密码
    public static final RequestRateLimiter PUB_AUTH_4IP = createRateLimiter(10);
    // 公开对话
    public static final RequestRateLimiter PUB_CHAT_4IP = createRateLimiter(60);
    // API 网关
    public static final RequestRateLimiter API_GATEWAY_4IP = createRateLimiter(2000);
    // 全站访问频率
    public static final RequestRateLimiter GLOBAL_4USER = createRateLimiter(300);
    // 全站访问频率
    public static final RequestRateLimiter GLOBAL_4IP = createRateLimiter(3000);

    // --

    // 按系数缩放阈值，至少 1 次
    private static long scale(int limit, double factor) {
        long scaled = Math.round(limit * factor);
        return Math.max(1, Math.min(Integer.MAX_VALUE, scaled));
    }

    // m=m, h=m*30
    private static RequestRateLimiter createRateLimiter(int minuteLimit) {
        return createRateLimiter(new int[]{60, 60 * 60}, new int[]{minuteLimit, minuteLimit * 30});
    }

    /**
     * @param seconds
     * @param limits
     * @return
     */
    public static RequestRateLimiter createRateLimiter(int[] seconds, int[] limits) {
        Assert.isTrue(seconds.length == limits.length, "Rule pair does not match");
        double factor = factor();
        if (factor <= 0) return NO_LIMITS;

        Set<RequestLimitRule> rules = new HashSet<>();
        for (int i = 0; i < seconds.length; i++) {
            rules.add(RequestLimitRule.of(Duration.ofSeconds(seconds[i]), scale(limits[i], factor)));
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
        double factor = factor();
        if (factor <= 0) return NO_LIMITS;

        Set<RequestLimitRule> rules = new HashSet<>();
        if (m != null && m > 0) rules.add(RequestLimitRule.of(Duration.ofSeconds(60), scale(m, factor)));
        if (h != null && h > 0) rules.add(RequestLimitRule.of(Duration.ofHours(1), scale(h, factor)));
        if (d != null && d > 0) rules.add(RequestLimitRule.of(Duration.ofDays(1), scale(d, factor)));

        return rules.isEmpty() ? NO_LIMITS : new InMemorySlidingWindowRequestRateLimiter(rules);
    }
}
