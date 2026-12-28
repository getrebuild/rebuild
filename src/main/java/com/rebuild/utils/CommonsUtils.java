/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.utils;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.persist4j.engine.NullValue;
import cn.hutool.core.date.DateException;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import com.hankcs.hanlp.dictionary.py.Pinyin;
import com.hankcs.hanlp.dictionary.py.PinyinDictionary;
import com.hankcs.hanlp.utility.TextUtility;
import com.rebuild.core.Application;
import com.rebuild.core.BootApplication;
import com.rebuild.core.RebuildException;
import com.rebuild.core.support.Executor2;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.collections4.IterableUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang.StringEscapeUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.math.RandomUtils;
import org.apache.commons.lang3.ClassUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.core.io.ClassPathResource;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Collator;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * 通用工具类
 *
 * @author devezhao
 * @since 01/31/2019
 */
@Slf4j
public class CommonsUtils {

    // 打印开发级别日志
    public static final boolean DEVLOG = BootApplication.devMode();

    // 通用分隔符
    public static final String COMM_SPLITER = "$$$$";
    // 通用分隔符 REGEX
    public static final String COMM_SPLITER_RE = "\\$\\$\\$\\$";

    private static final Pattern PATT_PLAINTEXT = Pattern.compile("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]+");

    private static final char[] SPECIAL_CHARS = "`~!@#$%^&*()_+=-{}|[];':\",./<>?".toCharArray();

    /**
     * 不含特殊字符。不允许除 `数字` `字母` `中文` `_` `-` 及空格以外的字符
     *
     * @param text
     * @return
     */
    public static boolean isPlainText(String text) {
        return !text.contains(" ") && PATT_PLAINTEXT.matcher(text).matches();
    }

    /**
     * 是否为特殊字符
     *
     * @param ch
     * @return
     */
    public static boolean isSpecialChar(char ch) {
        for (char c : SPECIAL_CHARS) {
            if (c == ch) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param text
     * @param maxLength
     * @return
     */
    public static String maxstr(String text, int maxLength) {
        if (text == null) return null;
        if (text.length() > maxLength) return text.substring(0, maxLength);
        return text;
    }

    /**
     * @param text
     * @return
     * @see StringEscapeUtils#escapeHtml(String)
     */
    public static String escapeHtml(Object text) {
        if (text == null || StringUtils.isBlank(text.toString())) {
            return StringUtils.EMPTY;
        }

        // https://www.php.net/htmlspecialchars
        return text.toString()
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
                .replace(">", "&gt;")
                .replace("<", "&lt;");
    }

    /**
     * @param text
     * @return
     * @see #escapeHtml(Object)
     */
    public static String sanitizeHtml(Object text) {
        if (text == null || StringUtils.isBlank(text.toString())) {
            return StringUtils.EMPTY;
        }

        return text.toString()
                .replaceAll("(?i)</script>", "script")
                .replaceAll("(?i)<script>", "script")
                .replaceAll("(?i)<script ", "script")
                .replaceAll("(?i)</style>", "style")
                .replaceAll("(?i)<style>", "style")
                .replaceAll("(?i)<style ", "style")
                .replaceAll("(?i)</iframe>", "iframe")
                .replaceAll("(?i)<iframe>", "iframe")
                .replaceAll("(?i)<iframe ", "iframe")
                .replaceAll("(?i)<img ", "img");
    }

    /**
     * @param text
     * @return
     * @see StringEscapeUtils#escapeSql(String)
     */
    public static String escapeSql(Object text) {
        // https://github.com/getrebuild/rebuild/issues/594
        text = text.toString().replace("\\'", "'");
        // https://gitee.com/getrebuild/rebuild/issues/IA5G7U
        text = text.toString().replace("\\", "\\\\");
        return StringEscapeUtils.escapeSql((String) text);
    }

    /**
     * 获取 classpath 下的配置文件流
     *
     * @param file
     * @return
     * @see org.springframework.util.ResourceUtils#getFile(URI)
     */
    public static InputStream getStreamOfRes(String file) throws IOException {
        return new ClassPathResource(file, CommonsUtils.class.getClassLoader()).getInputStream();
    }

    /**
     * 获取 classpath 下的配置文件内容
     *
     * @param file
     * @return
     */
    public static String getStringOfRes(String file) {
        try (InputStream is = getStreamOfRes(file)) {
            return IOUtils.toString(is, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            log.error("Cannot load resource file : {}", file);
            return null;
        }
    }

    /**
     * 随机 Hex(32)
     *
     * @return
     */
    public static String randomHex() {
        return randomHex(false);
    }

    /**
     * 随机 Hex(32)
     *
     * @param simple Remove `-`
     * @return
     */
    public static String randomHex(boolean simple) {
        String hex = UUID.randomUUID().toString();
        if (simple) hex = hex.replace("-", "");
        return hex;
    }

    /**
     * 指定范围的随机数
     *
     * @param s
     * @param e
     * @return
     * @see RandomUtils#nextInt(int)
     */
    public static int randomInt(int s, int e) {
        int rnd = RandomUtils.nextInt(e);
        return rnd < s ? rnd + s : rnd;
    }

    /**
     * 转整数（四舍五入）
     *
     * @param number
     * @return
     * @see cn.devezhao.commons.ObjectUtils#toLong(Object)
     */
    public static Long toLongHalfUp(Object number) {
        double doubleValue = ObjectUtils.toDouble(number);
        return BigDecimal.valueOf(doubleValue)
                .setScale(0, RoundingMode.HALF_UP).longValue();
    }

    /**
     * 打印调用栈 `dev only`
     */
    public static void printStackTrace() {
        if (Application.devMode() || log.isDebugEnabled()) {
            StackTraceElement[] trace = Thread.currentThread().getStackTrace();
            for (StackTraceElement traceElement : trace) {
                System.err.println("\tat " + traceElement);
            }
        }
    }

    /**
     * @param strs
     * @param search
     * @return
     * @see StringUtils#containsIgnoreCase(String, String)
     */
    public static boolean containsIgnoreCase(String[] strs, String search) {
        for (String s : strs) {
            if (StringUtils.containsIgnoreCase(s, search)) return true;
        }
        return false;
    }

    /**
     * @param str
     * @return
     */
    public static boolean isExternalUrl(String str) {
        return str != null
                && (str.startsWith("http://") || str.startsWith("https://"));
    }

    /**
     * URL 安全校验（防 SSRF），仅允许 HTTP/HTTPS 且拒绝内网地址
     *
     * @param url
     * @throws RebuildException
     */
    public static void checkUrlSafe(String url) {
        if (url == null) {
            throw new RebuildException("Only HTTP/HTTPS URLs are allowed");
        }
        url = url.trim();
        if (!url.regionMatches(true, 0, "http://", 0, 7)
                && !url.regionMatches(true, 0, "https://", 0, 8)) {
            throw new RebuildException("Only HTTP/HTTPS URLs are allowed");
        }

        try {
            String host = new URL(url).getHost();
            InetAddress[] addrs = InetAddress.getAllByName(host);
            for (InetAddress addr : addrs) {
                if (isInternalAddress(addr)) {
                    throw new RebuildException("Access to internal network addresses is not allowed");
                }
            }
        } catch (RebuildException e) {
            throw e;
        } catch (Exception e) {
            throw new RebuildException("URL resolution failed : " + url);
        }
    }

    /**
     * 是否为内网或不允许访问的地址
     *
     * @param addr
     * @return
     */
    public static boolean isInternalAddress(InetAddress addr) {
        if (addr.isLoopbackAddress() || addr.isSiteLocalAddress()
                || addr.isLinkLocalAddress() || addr.isAnyLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }

        byte[] ip = addr.getAddress();
        if (ip.length == 4) {
            int b0 = ip[0] & 0xff;
            int b1 = ip[1] & 0xff;
            // 0.0.0.0/8, 100.64.0.0/10 (CGNAT), 240.0.0.0/4 (保留)
            return b0 == 0 || (b0 == 100 && (b1 & 0xc0) == 64) || (b0 & 0xf0) == 0xf0;
        }
        if (ip.length == 16) {
            // fc00::/7 (IPv6 ULA)
            if ((ip[0] & 0xfe) == 0xfc) return true;
            // ::/96 (IPv4 兼容) 与 ::ffff:0:0/96 (IPv4 映射)
            if (isZeroPrefix(ip, 0, 10)) {
                if (ip[10] == 0 && ip[11] == 0) return true;
                if (ip[10] == (byte) 0xff && ip[11] == (byte) 0xff) return true;
            }
            // 64:ff9b::/96 (NAT64)
            if (ip[0] == 0x00 && ip[1] == 0x64 && ip[2] == (byte) 0xff && ip[3] == (byte) 0x9b
                    && isZeroPrefix(ip, 4, 12)) {
                return true;
            }
            // 2002::/16 (6to4)
            return ip[0] == 0x20 && ip[1] == 0x02;
        }
        return false;
    }

    private static boolean isZeroPrefix(byte[] ip, int from, int to) {
        for (int i = from; i < to; i++) {
            if (ip[i] != 0) return false;
        }
        return true;
    }

    /**
     * 判断任意对象是否不为空
     *
     * @param any
     * @return
     */
    public static boolean hasLength(Object any) {
        if (any == null) return false;
        if (any.getClass().isArray()) return ((Object[]) any).length > 0;
        if (any instanceof Collection) return !((Collection<?>) any).isEmpty();
        if (NullValue.is(any)) return false;
        return !any.toString().isEmpty();
    }

    /**
     * 值相等
     *
     * @param a
     * @param b
     * @return
     */
    @SuppressWarnings("unchecked")
    public static boolean isSame(Object a, Object b) {
        if (NullValue.isNull(a) && NullValue.isNull(b)) return true;
        if (NullValue.isNull(a) || NullValue.isNull(b)) return false;
        if (Objects.equals(a, b)) return true;

        // 数字
        if (a instanceof Number && b instanceof Number) {
            if (isInteger(a) && isInteger(b)) {
                return ((Number) a).longValue() == ((Number) b).longValue();
            }
            if (a instanceof BigDecimal && b instanceof BigDecimal) {
                return ((BigDecimal) a).compareTo((BigDecimal) b) == 0;
            }

            BigDecimal d1 = BigDecimal.valueOf(ObjectUtils.toDouble(a)).setScale(8, RoundingMode.HALF_UP);
            BigDecimal d2 = BigDecimal.valueOf(ObjectUtils.toDouble(b)).setScale(8, RoundingMode.HALF_UP);
            return d1.equals(d2);
        }

        // 集合/数组
        if ((a instanceof Collection || a instanceof Object[]) && (b instanceof Collection || b instanceof Object[])) {
            Collection<Object> aColl;
            if (a instanceof Object[]) aColl = Arrays.asList((Object[]) a);
            else aColl = (Collection<Object>) a;
            Collection<Object> bColl;
            if (b instanceof Object[]) bColl = Arrays.asList((Object[]) b);
            else bColl = (Collection<Object>) b;

            if (aColl.size() != bColl.size()) return false;
            if (aColl.isEmpty()) return true;
            for (Object o : aColl) {
                if (IterableUtils.frequency(aColl, o) != IterableUtils.frequency(bColl, o)) return false;
            }
            return true;
        }

        return StringUtils.equals(a.toString(), b.toString());
    }

    // 是否整型数字
    private static boolean isInteger(Object v) {
        return v instanceof Byte || v instanceof Short || v instanceof Integer || v instanceof Long;
    }

    /**
     * @param filepath
     * @throws SecurityException
     */
    public static void checkSafeFilePath(String filepath) throws SecurityException {
        if (StringUtils.isBlank(filepath)) return;
        if (filepath.contains("../") || filepath.contains("..\\")
                || filepath.contains("<") || filepath.contains(">")) {
            throw new SecurityException("Attack path detected : " + escapeHtml(filepath));
        }
    }

    /**
     * @param input
     * @return
     */
    public static String safeFilterForShell(String input) throws SecurityException {
        if (StringUtils.isBlank(input)) return "";
        return input.replaceAll("[;&$`|!?#\\\\]+", "");
    }

    /**
     * 日期转换
     *
     * @param source
     * @return
     */
    public static Date parseDate(String source) {
        if (source.length() < 4) return null;

        if (source.length() <= 5) {
            return CalendarUtils.parse(source.substring(0, 4), "yyyy");
        }

        // be:4.4.10 ISO-8601
        if (source.contains("T")) {
            try {
                TemporalAccessor ta = DateTimeFormatter.ISO_DATE_TIME.parseBest(source,
                        ZonedDateTime::from, OffsetDateTime::from, LocalDateTime::from);
                if (ta instanceof ZonedDateTime) {
                    return Date.from(((ZonedDateTime) ta).toInstant());
                }
                if (ta instanceof OffsetDateTime) {
                    return Date.from(((OffsetDateTime) ta).toInstant());
                }
                LocalDateTime ldt = (LocalDateTime) ta;
                return Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant());
            } catch (DateTimeException ignored) {
            }
        }

        if (source.contains("-") || source.contains("年") || source.contains("/")) {
            // 去除括弧 eg. 2025年09月25日 (周四) 00:55:00
            if (source.contains("(") || source.contains(")")) {
                source = source.replaceAll("\\(.*?\\)", "").replaceAll("\\s+", " ");
            }

            String[] ss = source.split("[年月日\\-\\s:./]");
            for (int i = 0; i < ss.length; i++) {
                String s = ss[i];
                if (s.length() == 1) ss[i] = "0" + s;
            }

            source = StringUtils.join(ss, "-");
            source = source.replace("--", "-");
            if (source.endsWith("-")) source = source.substring(0, source.length() - 1);

            String format = "yyyy-MM-dd-HH-mm-ss-SSS".substring(0, Math.min(source.length(), 23));
            Date d = CalendarUtils.parse(source, format);
            if (d != null) return d;
        }

        try {
            Date d = CalendarUtils.parse(source);
            if (d != null) return d;
        } catch (DateException ignored) {
        }

        try {
            DateTime dt = DateUtil.parse(source);
            if (dt != null) return dt.toJdkDate();
        } catch (DateException ignored) {
        }

        return null;
    }

    /**
     * @param source
     * @return yyyy-MM-dd
     */
    public static String toUTCDate(String source) {
        Date d = parseDate(source);
        if (d == null) {
            log.warn("Cannot parse date from : {}", source);
            return null;
        }
        return CalendarUtils.getUTCDateFormat().format(d);
    }

    /**
     * @param source
     * @return yyyy-MM-dd HH:mm:ss
     */
    public static String toUTCDateTime(String source) {
        Date d = parseDate(source);
        if (d == null) {
            log.warn("Cannot parse date from : {}", source);
            return null;
        }
        return CalendarUtils.getUTCDateTimeFormat().format(d);
    }

    /**
     * 转为数组
     *
     * @param o
     * @return
     */
    public static Object[] toArray(Object o) {
        if (o == null) return new Object[0];
        if (o instanceof Object[]) return (Object[]) o;
        if (o instanceof Collection) return ((Collection<?>) o).toArray();

        if (o instanceof Iterable) {
            List<Object> c = new ArrayList<>();
            for (Object item : (Iterable<?>) o) c.add(item);
            return c.toArray();
        }
        return new Object[]{o};
    }

    /**
     * 转换成为拼音
     *
     * @param text
     * @param firstChar
     * @return
     */
    public static String convertToPinyinString(String text, boolean firstChar) {
        StringBuilder res = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (TextUtility.isChinese(c)) {
                List<Pinyin> pys = PinyinDictionary.convertToPinyin(String.valueOf(c), false);
                if (!pys.isEmpty()) {
                    String py = pys.get(0).getPinyinWithoutTone();
                    res.append(firstChar ? py.charAt(0) : py);
                }
            } else if (Character.isDigit(c) || Character.isLetter(c)) {
                res.append(c);
            }
        }
        // 只保留字母、数字、-
        return res.toString().replaceAll("[^a-zA-Z0-9\\-]", "").toUpperCase();
    }

    /**
     * @param prefix
     * @param hasHex
     * @return
     */
    public static String genPrettyName(String prefix, boolean hasHex) {
        String name = String.format("%s-%s",
                prefix == null ? "RB" : prefix,
                CalendarUtils.getPlainDateFormat().format(CalendarUtils.now()));
        if (hasHex) name += "-" + CommonsUtils.randomHex().split("-")[0];
        return name;
    }

    /**
     * 获取文件扩展名
     *
     * @param fileName
     * @return
     * @see Files#probeContentType(Path)
     */
    public static String getFileExtension(String fileName) {
        String mimeType = null;
        try {
            mimeType = Files.probeContentType(Paths.get(fileName));
        } catch (IOException ignored) {}

        if (mimeType == null && fileName.contains(".")) {
            return fileName.toLowerCase().substring(fileName.lastIndexOf(".") + 1);
        }
        return mimeType == null ? "unknown" : mimeType.split("/")[1];
    }

    /**
     * @param base64Data
     * @param dest
     */
    public static void base64ToFile(String base64Data, File dest) {
        byte[] decodedBytes = Base64.decodeBase64(base64Data);

        try (FileOutputStream fos = new FileOutputStream(dest)) {
            fos.write(decodedBytes);
        } catch (IOException e) {
            throw new RebuildException(e);
        }
    }

    /**
     * @param file
     * @return
     */
    public static String fileToBase64(File file) {
        try {
            byte[] fileBytes = Files.readAllBytes(file.toPath());
            return Base64.encodeBase64String(fileBytes);
        } catch (IOException e) {
            throw new RebuildException(e);
        }
    }

    /**
     * @param ex
     * @return
     */
    public static String getRootMessage(Throwable ex) {
        if (ex == null) return "";

        Throwable root = ExceptionUtils.getRootCause(ex);
        if (root == null) root = ex;

        String msg = StringUtils.trimToNull(root.getMessage());
        if (msg == null || "null".equals(msg)) {
            msg = null;
            // 根因消息不可读时，回退到异常链上第一个可读消息
            for (Throwable th : ExceptionUtils.getThrowableList(ex)) {
                String m = StringUtils.trimToNull(th.getMessage());
                if (m != null && !"null".equals(m)) {
                    msg = m;
                    break;
                }
            }
        }
        return msg == null ? ClassUtils.getShortClassName(root, "NULL") : msg;
    }

    /**
     * 是否图片
     *
     * @param file
     * @return
     */
    public static boolean isImageFile(File file) {
        return isImageFile(file.getName());
    }

    /**
     * 是否图片
     *
     * @param fileName
     * @return
     */
    public static boolean isImageFile(String fileName) {
        fileName = fileName.toLowerCase();
        return  fileName.endsWith(".gif")
                || fileName.endsWith(".png")
                || fileName.endsWith(".jpg")
                || fileName.endsWith(".jpeg")
                || fileName.endsWith(".bmp");
    }

    /**
     * 是否 Office
     *
     * @param file
     * @return
     */
    public static boolean isOfficeFile(File file) {
        String filename = file.getName().toLowerCase();
        return  filename.endsWith(".doc")
                || filename.endsWith(".docx")
                || filename.endsWith(".xls")
                || filename.endsWith(".xlsx")
                || filename.endsWith(".ppt")
                || filename.endsWith(".pptx");
    }

    /**
     * @param url
     * @return
     */
    public static String getHost(String url) {
        if (StringUtils.isBlank(url)) return null;

        try {
            return new URL(url).getHost();
        } catch (MalformedURLException e) {
            return null;
        }
    }

    /**
     * 中文排序（A-Z）
     *
     * @param list
     * @param byValue
     */
    public static void sortChinese(List<?> list, ByValue byValue) {
        Comparator<Object> comparator = Collator.getInstance(Locale.CHINESE);
        list.sort((foo, bar) -> {
            String fooLetter = byValue.value(foo);
            String barLetter = byValue.value(bar);
            return comparator.compare(fooLetter, barLetter);
        });
    }

    /**
     * 线程安全测试
     *
     * @param executor
     */
    public static void threadSafeTest(Executor2<?> executor) {
        ExecutorService es = Executors.newFixedThreadPool(50);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(50);
        for (int i = 0; i < 50; i++) {
            es.submit(() -> {
                start.await();
                for (int j = 0; j < 2000; j++) {
                    executor.exec();
                }
                done.countDown();
                return null;
            });
        }

        start.countDown();
        try {
            done.await();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }
}
