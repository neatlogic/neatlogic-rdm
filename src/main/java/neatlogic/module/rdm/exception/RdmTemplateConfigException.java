package neatlogic.module.rdm.exception;

import neatlogic.framework.exception.core.ApiRuntimeException;

/** 提示冲突的应用配置项或模板，便于定位跨项目复制时的错误。 */
public class RdmTemplateConfigException extends ApiRuntimeException {
    public RdmTemplateConfigException(String field, String reasonKey) {
        super("rdmtemplate." + reasonKey, field);
    }
}
