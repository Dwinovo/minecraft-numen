package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.client.community.Catalog.Detail;
import com.dwinovo.numen.api.client.community.Catalog.Profile;
import com.dwinovo.numen.oauth.BrowserAuthorization;
import com.dwinovo.numen.oauth.CredentialStore;
import com.dwinovo.numen.oauth.OAuthException;
import com.dwinovo.numen.oauth.OAuthHttp;
import com.dwinovo.numen.oauth.TokenResponse;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.*;

/** 一个游戏实例一份。阻塞操作在后台串行,包括刷新令牌的轮换。界面只读快照,不接触凭据。 */
public final class CommunityAccount {
    private static final String CLIENT = "numen-minecraft";
    private static final List<String> SCOPES = List.of("profile:read", "resources:download", "offline_access");

    private final CommunityApi api;
    private final BrowserAuthorization browser = new BrowserAuthorization();
    private final BrowserAuthorization.Server server;
    private final CredentialStore store;
    private final String key;
    private final Consumer<String> open;
    private final String revoke;

    private boolean initialized;
    private boolean persisted;
    private volatile String refresh;
    private String access;
    private long expiresAt;
    private volatile Profile profile;
    private volatile boolean sessionOnly;
    private volatile boolean authorizing;

    public CommunityAccount(CommunityApi api, CredentialStore store, String key, Consumer<String> open) {
        this.api = api;
        this.store = store;
        this.key = key;
        this.open = open;
        String issuer = api.site.resolve("/api/auth").toString();
        server = new BrowserAuthorization.Server(issuer, issuer + "/oauth2/authorize", issuer + "/oauth2/token", true);
        revoke = issuer + "/oauth2/revoke";
    }

    public boolean hasSession() { return refresh != null; }
    public Profile profile() { return profile; }
    public boolean sessionOnly() { return sessionOnly; }
    public boolean authorizing() { return authorizing; }

    public void cancel() {
        browser.cancelAll();
    }

    /** 进入账号页时尝试恢复。没存凭据不会打开浏览器。 */
    public synchronized void restore() {
        initialize();
        if (refresh != null && profile == null) identify();
    }

    private void initialize() {
        if (initialized) return;
        try {
            refresh = store.get(key);
            persisted = refresh != null;
        } catch (RuntimeException | LinkageError unavailable) {
            sessionOnly = true;
        }
        initialized = true;
    }

    public synchronized void login() {
        initialize();
        if (refresh == null) {
            authorizing = true;
            try {
                save(browser.authorize(server, redirect -> CLIENT, api.resource, SCOPES, open).tokens());
            } catch (OAuthException refused) {
                throw new CommunityFailure("access_denied".equals(refused.error()) ? DENIED : LOGIN);
            } catch (CancellationException | InterruptedException cancelled) {
                throw new CommunityFailure(DENIED);
            } catch (CommunityFailure failure) {
                throw failure;
            } catch (Exception failed) {
                throw new CommunityFailure(OFFLINE);
            } finally {
                authorizing = false;
            }
        }
        identify();
    }

    private void identify() {
        profile = authenticated(api::me);
    }

    /** 本次安装始终用玩家看到的那份详情,授权或刷新回来也不再查 latest。 */
    public synchronized byte[] download(Detail selected) {
        if (profile == null) login();
        return authenticated(token -> api.download(selected, token));
    }

    private <T> T authenticated(Function<String, T> request) {
        if (access == null || System.currentTimeMillis() >= expiresAt) renew();
        try {
            return request.apply(access);
        } catch (CommunityFailure e) {
            if (e.reason != LOGIN) throw e;
            renew();
            return request.apply(access);
        }
    }

    private void renew() {
        try {
            save(TokenResponse.refresh(server.token(), refresh, CLIENT, api.resource));
        } catch (OAuthException failure) {
            if ("invalid_grant".equals(failure.error())) {
                clear();
                throw new CommunityFailure(LOGIN);
            }
            throw new CommunityFailure(OFFLINE);
        } catch (IOException | InterruptedException e) {
            throw new CommunityFailure(OFFLINE);
        }
    }

    private void save(TokenResponse tokens) {
        if (tokens.expiresIn() < 1 || tokens.refreshToken() == null || tokens.refreshToken().isBlank())
            throw new CommunityFailure(INVALID);
        refresh = tokens.refreshToken();
        access = tokens.accessToken();
        expiresAt = System.currentTimeMillis() + tokens.expiresIn() * 1000;
        try {
            store.put(key, refresh);
            persisted = true;
            sessionOnly = false;
        } catch (RuntimeException | LinkageError unavailable) {
            sessionOnly = true;
        }
    }

    /** 即使断网也先在本机退出。返回远端是否确认撤销。 */
    public synchronized boolean logout() {
        initialize();
        String token = refresh;
        clear();
        if (token == null) return true;
        try {
            OAuthHttp.revoke(revoke, CLIENT, token);
            return true;
        } catch (IOException | InterruptedException | OAuthException offline) {
            return false;
        }
    }

    private void clear() {
        if (persisted) {
            try {
                store.remove(key);
                persisted = false;
            } catch (RuntimeException | LinkageError unavailable) {
                throw new CommunityFailure(STORAGE);
            }
        }
        refresh = null;
        access = null;
        profile = null;
        sessionOnly = false;
    }
}
