package neatlogic.module.rdm.api.issue;

import com.alibaba.fastjson.JSON;
import neatlogic.framework.exception.core.ApiRuntimeException;
import neatlogic.framework.rdm.dto.IssueVo;

/** 历史选项允许随其他字段原样提交，新增和修改必须使用有效选项。 */
public class TemplateSelectHistoryTest {
    /** 验证单选、多选、历史原值以及跨应用引用。 */
    public static void main(String[] args) {
        IssueVo old = issue("['现场','电话']");
        SaveIssueApi.validateSelectValues(issue("['电话','现场']"), old);
        SaveIssueApi.validateSelectValues(issue("['微信']"), old);
        SaveIssueApi.validateSelectValues(issue("[]"), old);
        reject(issue("['现场']"), old);
        reject(issue("['电话','微信']"), old);
        reject(issue("['现场']"), null);
        old.setAppId(2L);
        reject(issue("['电话','现场']"), old);
    }

    /** 模拟后端已读取当前属性配置的工作项。 */
    private static IssueVo issue(String values) {
        return JSON.parseObject("{appId:1,attrList:[{attrId:11,attrName:'source',attrType:'select',"
                + "config:{members:['电话','微信'],isMultiple:0},valueList:" + values + "}]}", IssueVo.class);
    }

    /** 必须拒绝失效值。 */
    private static void reject(IssueVo input, IssueVo old) {
        try {
            SaveIssueApi.validateSelectValues(input, old);
            throw new AssertionError("应拒绝失效选项");
        } catch (ApiRuntimeException expected) {
            // 符合预期。
        }
    }
}
