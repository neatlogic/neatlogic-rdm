package neatlogic.module.rdm.service;

import org.apache.commons.lang3.StringUtils;

/** 项目和模板共用的状态流转范围规则。 */
public final class StatusScopeUtils {
    private StatusScopeUtils() {
    }

    /** 旧配置未指定范围时按全部可用处理，原始与复制专属状态不能直接互转。 */
    public static boolean isCompatible(String fromScope, String toScope) {
        return StringUtils.isBlank(fromScope) || StringUtils.isBlank(toScope)
                || "all".equals(fromScope) || "all".equals(toScope) || fromScope.equals(toScope);
    }
}
