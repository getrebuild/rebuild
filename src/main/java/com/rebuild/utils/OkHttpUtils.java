/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.utils;

import cn.devezhao.commons.identifier.ComputerIdentifier;
import com.alibaba.fastjson.JSON;
import com.rebuild.core.Application;
import com.rebuild.core.RebuildException;
import com.rebuild.core.support.RebuildConfiguration;
import lombok.extern.slf4j.Slf4j;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.SystemUtils;
import org.springframework.http.HttpHeaders;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static java.util.Locale.getDefault;

/**
 * okhttp3 调用封装
 *
 * @author devezhao
 * @see org.springframework.http.HttpStatus
 * @see HttpHeaders
 * @since 2020/7/15
 */
@Slf4j
public class OkHttpUtils {

    private static OkHttpClient okHttpClient = null;
    private static OkHttpClient okHttpClientUnsafe = null;

    public static final String RB_UA = String.format("RB/%s (%s/%s)",
            Application.BUILD, SystemUtils.OS_NAME, SystemUtils.JAVA_SPECIFICATION_VERSION);

    public static final String RB_LANG = getDefault().getLanguage() + "_" + getDefault().getCountry();

    private static String RB_CI;

    /**
     * 获取客户端，如本类提供的 GET/POST 方法无法满足需求，可以自己构建然后通过此 Client 调用。
     * 注意不要修改此 Client 的默认行为，如果需要修改应该自己构建一个 Client
     *
     * @return
     */
    synchronized
    public static OkHttpClient getHttpClient() {
        if (okHttpClient == null) {
            okHttpClient = new OkHttpClient.Builder()
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(120, TimeUnit.SECONDS)
                    .readTimeout(120, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .hostnameVerifier((s, sslSession) -> true)  // NOT SAFE!!!
                    .build();
        }
        return okHttpClient;
    }

    /**
     * 忽略证书错误的 OkHttpClient
     *
     * @return
     */
    protected static OkHttpClient getHttpClientUnsafe() {
        if (okHttpClientUnsafe != null) return okHttpClientUnsafe;

        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                    new X509TrustManager() {
                        @Override
                        public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        }
                        @Override
                        public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        }
                        @Override
                        public X509Certificate[] getAcceptedIssuers() {
                            return new X509Certificate[]{};
                        }
                    }
            };

            SSLContext sslContext = SSLContext.getInstance("SSL");
            sslContext.init(null, trustAllCerts, new java.security.SecureRandom());
            SSLSocketFactory sslSocketFactory = sslContext.getSocketFactory();

            okHttpClientUnsafe = new OkHttpClient.Builder()
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(120, TimeUnit.SECONDS)
                    .readTimeout(120, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .sslSocketFactory(sslSocketFactory, (X509TrustManager) trustAllCerts[0])
                    .hostnameVerifier((s, sslSession) -> true)  // NOT SAFE!!!
                    .build();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return okHttpClientUnsafe;
    }

    /**
     * GET
     *
     * @param url
     * @return
     * @throws IOException
     */
    public static String get(String url) throws IOException {
        return get(url, null, null, 0);
    }

    /**
     * GET with headers
     *
     * @param url
     * @param headers
     * @return
     * @throws IOException
     */
    public static String get(String url, Map<String, String> headers) throws IOException {
        return get(url, headers, null, 0);
    }

    /**
     * GET with headers and charset
     *
     * @param url
     * @param headers
     * @param charset
     * @return
     * @throws IOException
     */
    public static String get(String url, Map<String, String> headers, String charset) throws IOException {
        return get(url, headers, charset, 0);
    }

    /**
     * GET with headers and charset and timeout
     *
     * @param url
     * @param headers
     * @param charset
     * @param timeout
     * @return
     * @throws IOException
     */
    public static String get(String url, Map<String, String> headers, String charset, int timeout) throws IOException {
        OkHttpClient httpClient = getHttpClient();
        // 复用
        if (timeout > 0) {
            httpClient = httpClient.newBuilder()
                    .connectTimeout(timeout, TimeUnit.SECONDS)
                    .writeTimeout(timeout, TimeUnit.SECONDS)
                    .readTimeout(timeout, TimeUnit.SECONDS)
                    .build();
        }

        long ms = System.currentTimeMillis();
        try {
            return get(httpClient, parseUrl(url), headers, charset);
        } finally {
            ms = System.currentTimeMillis() - ms;
            if (ms > 3000) log.warn("Http GET `{}` time {}ms", url, ms);
        }
    }

    /**
     * GET with custom client and normalized url
     *
     * @param httpClient
     * @param url
     * @param headers
     * @param charset
     * @return
     * @throws IOException
     */
    public static String get(OkHttpClient httpClient, HttpUrl url, Map<String, String> headers, String charset)
            throws IOException {
        Request.Builder builder = new Request.Builder().url(url);
        Request request = useHeaders(builder, headers).build();

        try (Response response = httpClient.newCall(request).execute()) {
            // fix:4.2.4
            if (!response.isSuccessful()) {
                throw new RebuildException("Unexpected code : " + response);
            }

            byte[] b = Objects.requireNonNull(response.body()).bytes();
            return new String(b, StringUtils.defaultIfBlank(charset, AppUtils.UTF8));
        }
    }

    /**
     * POST
     *
     * @param url
     * @param reqData
     * @return
     * @throws IOException
     */
    public static String post(String url, Object reqData) throws IOException {
        return post(url, reqData, null, 0);
    }

    /**
     * POST with headers
     *
     * @param url
     * @param reqData JSON or Map or Others
     * @param headers
     * @return
     * @throws IOException
     */
    public static String post(String url, Object reqData, Map<String, String> headers) throws IOException {
        return post(url, reqData, headers, 0);
    }

    /**
     * POST with headers and timeout
     *
     * @param url
     * @param reqData
     * @param headers
     * @param timeout
     * @return
     * @throws IOException
     */
    public static String post(String url, Object reqData, Map<String, String> headers, int timeout) throws IOException {
        OkHttpClient httpClient = getHttpClient();
        // 复用
        if (timeout > 0) {
            httpClient = httpClient.newBuilder()
                    .connectTimeout(timeout, TimeUnit.SECONDS)
                    .writeTimeout(timeout, TimeUnit.SECONDS)
                    .readTimeout(timeout, TimeUnit.SECONDS)
                    .build();
        }

        long ms = System.currentTimeMillis();
        try {
            return post(httpClient, parseUrl(url), reqData, headers);
        } finally {
            ms = System.currentTimeMillis() - ms;
            if (ms > 3000) log.warn("Http POST `{}` time {}ms", url, ms);
        }
    }

    /**
     * POST with custom client and normalized url
     *
     * @param httpClient
     * @param url
     * @param reqData JSON or Map or Others
     * @param headers
     * @return
     * @throws IOException
     */
    public static String post(OkHttpClient httpClient, HttpUrl url, Object reqData, Map<String, String> headers)
            throws IOException {
        Request.Builder builder = new Request.Builder().url(url);
        Request request = useHeaders(builder, headers)
                .post(buildRequestBody(reqData))
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            // fix:4.2.4
            if (!response.isSuccessful()) {
                throw new RebuildException("Unexpected code : " + response);
            }

            byte[] b = Objects.requireNonNull(response.body()).bytes();
            return new String(b, StandardCharsets.UTF_8);
        }
    }

    private static RequestBody buildRequestBody(Object reqData) {
        RequestBody requestBody;

        // JSON
        if (reqData instanceof JSON) {
            requestBody = RequestBody.create(((JSON) reqData).toJSONString(), MediaType.parse("application/json"));
        }
        // Map
        else if (reqData instanceof Map) {
            FormBody.Builder formBuilder = new FormBody.Builder();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) reqData).entrySet()) {
                Object v = e.getValue();
                formBuilder.add(e.getKey().toString(), v == null ? StringUtils.EMPTY : v.toString());
            }
            requestBody = formBuilder.build();
        }
        // Text
        else {
            requestBody = RequestBody.create(reqData == null ? "" : reqData.toString(), MediaType.parse("text/plain"));
        }
        return requestBody;
    }

    /**
     * GET binary file
     *
     * @param url
     * @return
     * @throws IOException
     */
    public static File readBinary(String url) throws IOException {
        File d = RebuildConfiguration.getFileOfTemp("download." + CommonsUtils.randomHex(true));
        boolean s = readBinary(url, d, null);
        return s && d.exists() ? d : null;
    }

    /**
     * GET binary file with custom client and normalized url
     *
     * @param httpClient
     * @param url
     * @return
     * @throws IOException
     */
    public static File readBinary(OkHttpClient httpClient, HttpUrl url) throws IOException {
        File d = RebuildConfiguration.getFileOfTemp("download." + CommonsUtils.randomHex(true));
        boolean s = readBinary(httpClient, url, d, null);
        return s && d.exists() ? d : null;
    }

    /**
     * GET binary into file
     *
     * @param url
     * @param dest
     * @param headers
     * @return
     * @throws IOException
     */
    public static boolean readBinary(String url, File dest, Map<String, String> headers) throws IOException {
        return readBinary(getHttpClient(), parseUrl(url), dest, headers);
    }

    /**
     * GET binary into file with custom client and normalized url
     *
     * @param httpClient
     * @param url
     * @param dest
     * @param headers
     * @return
     * @throws IOException
     */
    public static boolean readBinary(OkHttpClient httpClient, HttpUrl url, File dest, Map<String, String> headers)
            throws IOException {
        Request.Builder builder = new Request.Builder().url(url);
        Request request = useHeaders(builder, headers).build();

        try (Response response = httpClient.newCall(request).execute()) {
            // fix:4.2.4
            if (!response.isSuccessful()) {
                log.error("Unexpected code : {}", response);
                return false;
            }

            try (InputStream is = Objects.requireNonNull(response.body()).byteStream()) {
                try (BufferedInputStream bis = new BufferedInputStream(is)) {
                    try (OutputStream os = Files.newOutputStream(dest.toPath())) {
                        byte[] chunk = new byte[1024];
                        int count;
                        while ((count = bis.read(chunk)) != -1) {
                            os.write(chunk, 0, count);
                        }
                        os.flush();
                    }
                }
            }
        }
        return true;
    }

    private static HttpUrl parseUrl(String url) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) throw new IllegalArgumentException("unexpected url: " + url);
        return parsed;
    }

    /**
     * Add common headers
     *
     * @param builder
     * @param headers
     * @return
     */
    public static Request.Builder useHeaders(Request.Builder builder, Map<String, String> headers) {
        builder.addHeader(HttpHeaders.USER_AGENT, RB_UA);
        builder.addHeader(HttpHeaders.ACCEPT_LANGUAGE, RB_LANG);

        if (RB_CI == null) RB_CI = ComputerIdentifier.generateIdentifierKey();
        builder.addHeader("X-RB-CI", RB_CI);

        if (!MapUtils.isEmpty(headers)) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                builder.addHeader(e.getKey(), e.getValue());
            }
        }
        return builder;
    }
}
