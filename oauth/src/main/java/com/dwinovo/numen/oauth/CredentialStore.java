package com.dwinovo.numen.oauth;

/**
 * 登录凭据存在哪:宿主给的一个只存字符串的口。令牌与密钥只在这里,
 * 永不进日志、永不进配置文件。
 */
public interface CredentialStore {

    /** 没有是 {@code null}。 */
    String get(String key);

    void put(String key, String value);

    void remove(String key);
}
