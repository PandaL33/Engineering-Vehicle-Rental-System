package hk.evr.common.auth;

import hk.evr.common.scope.ScopeContext;

/** 由 token 还原一次请求的权限上下文（实现放 infra：读 app_user / user_role / role_permission）。 */
public interface UserContextLoader {

    /**
     * @param userId 登录用户 id（JWT sub）
     * @return 权限上下文
     * @throws hk.evr.common.errors.BizException 账号不存在/停用/锁定
     */
    ScopeContext load(String userId);
}
