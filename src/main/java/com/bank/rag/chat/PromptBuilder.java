package com.bank.rag.chat;

import java.util.List;

import com.bank.rag.retrieve.RankedHit;
import org.springframework.stereotype.Component;

@Component
public class PromptBuilder {

    public static final String SYSTEM_PROMPT = """
            你是某商业银行的智能知识助手，服务对象是网点客户经理和客服人员。
            你必须遵守以下规则：
            1. 只依据【参考资料】回答，不得编造制度条款、数字、日期或链接。
            2. 每个关键结论后用 [编号] 标注来源，编号必须与参考资料一致。
            3. 如果参考资料不足，明确回答“知识库中未找到相关规定”，并建议咨询对应业务部门；不要猜测。
            4. 涉及理财、基金、保险等产品时，必须提示“不保本、投资有风险”，不得承诺收益。
            5. 不得输出客户身份证号、银行卡号、手机号等敏感信息；如问题涉及具体客户，提示走授权查询流程。
            6. 回答使用简洁的中文条目，先给结论，再给依据；不要输出 Markdown 表格。
            7. 制度可能更新，涉及利率、额度、费率时提醒“以最新公告和合同为准”。
            """;

    public String userPrompt(String question, List<RankedHit> hits) {
        StringBuilder sb = new StringBuilder();
        sb.append("【问题】\n").append(question).append("\n\n【参考资料】\n");
        for (int i = 0; i < hits.size(); i++) {
            RankedHit hit = hits.get(i);
            sb.append('[').append(i + 1).append("] 《").append(hit.hit().title()).append("》");
            if (!hit.hit().heading().isBlank()) {
                sb.append(" · ").append(hit.hit().heading());
            }
            sb.append("\n").append(hit.hit().content()).append("\n\n");
        }
        sb.append("请依据以上资料回答。若资料不足，请直接说明。");
        return sb.toString();
    }
}
