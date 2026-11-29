package com.bank.rag.retrieve;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * 轻量查询理解：同义词扩展 + 领域识别 + 关键词抽取。
 * 生产环境可以把这里替换成 LLM 查询改写 / 意图分类。
 */
@Component
public class QueryAnalyzer {

    private static final Map<String, String> SYNONYMS = Map.ofEntries(
            Map.entry("房贷", "个人住房贷款 住房贷款"),
            Map.entry("首付", "首付款 首付比例"),
            Map.entry("提前还款", "提前还贷 违约金 预约"),
            Map.entry("多少年", "贷款期限 期限 年限"),
            Map.entry("多久", "期限 时限"),
            Map.entry("审批", "审批 时限 工作日"),
            Map.entry("期限", "期限 年限 不超过"),
            Map.entry("逾期", "罚息 复利 违约金 逾期"),
            Map.entry("罚息", "逾期 罚息 复利 1.5倍"),
            Map.entry("信用卡", "免息期 最低还款 年费 分期 违约金"),
            Map.entry("年费", "刷卡免年费"),
            Map.entry("理财", "理财产品 风险等级 适当性"),
            Map.entry("风险等级", "R1 R2 R3 R4 R5 风险测评"),
            Map.entry("R3", "R3 平衡型 中风险"),
            Map.entry("R4", "R4 成长型 中高风险"),
            Map.entry("R5", "R5 进取型 高风险"),
            Map.entry("65岁", "65周岁 冷静期 24小时"),
            Map.entry("冷静期", "24小时 冷静期"),
            Map.entry("反洗钱", "客户尽职调查 受益所有人 可疑交易"),
            Map.entry("转账", "转账限额 手机银行 UKey 人脸识别"),
            Map.entry("限额", "单笔限额 日累计限额"),
            Map.entry("征信", "信用报告 异议 20日"),
            Map.entry("存款保险", "50万 偿付限额"),
            Map.entry("挂失", "补卡 银行卡丢失 止付"),
            Map.entry("跨境汇款", "跨境 汇款 5万美元 便利化额度"),
            Map.entry("跨境", "跨境 汇款 5万美元 便利化额度"),
            Map.entry("小微企业", "流动资金贷款 普惠金融"),
            Map.entry("数据", "数据安全 数据泄露"),
            Map.entry("泄露", "数据泄露 报告 1小时"),
            Map.entry("脱敏", "脱敏 数据分类分级"),
            Map.entry("出境", "数据出境 安全评估"),
            Map.entry("分期", "手续费 账单分期"));

    private static final Map<String, String> DOMAIN_KEYWORDS = Map.ofEntries(
            Map.entry("房贷", "零售信贷"),
            Map.entry("首付", "零售信贷"),
            Map.entry("住房贷款", "零售信贷"),
            Map.entry("提前还款", "零售信贷"),
            Map.entry("逾期", "零售信贷"),
            Map.entry("征信", "零售信贷"),
            Map.entry("信用卡", "信用卡"),
            Map.entry("年费", "信用卡"),
            Map.entry("免息", "信用卡"),
            Map.entry("分期", "信用卡"),
            Map.entry("理财", "财富管理"),
            Map.entry("风险等级", "财富管理"),
            Map.entry("收益", "财富管理"),
            Map.entry("R3", "财富管理"),
            Map.entry("R4", "财富管理"),
            Map.entry("R5", "财富管理"),
            Map.entry("反洗钱", "合规反洗钱"),
            Map.entry("可疑交易", "合规反洗钱"),
            Map.entry("尽职调查", "合规反洗钱"),
            Map.entry("手机银行", "电子渠道"),
            Map.entry("转账", "电子渠道"),
            Map.entry("限额", "电子渠道"),
            Map.entry("数据", "数据安全"),
            Map.entry("脱敏", "数据安全"),
            Map.entry("出境", "数据安全"),
            Map.entry("泄露", "数据安全"),
            Map.entry("存款保险", "零售存款"),
            Map.entry("存款", "零售存款"),
            Map.entry("小微企业", "普惠金融"),
            Map.entry("流动资金", "普惠金融"),
            Map.entry("挂失", "客户服务"),
            Map.entry("补卡", "客户服务"),
            Map.entry("跨境", "客户服务"),
            Map.entry("网点", "客户服务"));

    private static final Set<String> STOPWORDS = Set.of(
            "什么", "怎么", "多少", "可以", "是否", "以及", "银行", "本行", "办理", "需要",
            "相关", "规定", "请问", "一下", "如何", "哪些", "这个", "那个", "的话", "吗", "呢");

    public String expand(String question) {
        StringBuilder sb = new StringBuilder(question.trim());
        for (Map.Entry<String, String> entry : SYNONYMS.entrySet()) {
            if (question.contains(entry.getKey())) {
                sb.append(' ').append(entry.getValue());
            }
        }
        return sb.toString();
    }

    public String detectDomain(String question) {
        for (Map.Entry<String, String> entry : DOMAIN_KEYWORDS.entrySet()) {
            if (question.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return "";
    }

    public List<String> terms(String question) {
        Set<String> terms = new LinkedHashSet<>();
        for (String synonym : SYNONYMS.keySet()) {
            if (question.contains(synonym)) {
                terms.add(synonym);
            }
        }
        String cleaned = question.replaceAll("[\\p{Punct}\\s，。！？；：、“”‘’（）《》【】]+", " ").trim();
        for (String part : cleaned.split("\\s+")) {
            if (part.length() >= 2 && part.length() <= 8 && !STOPWORDS.contains(part)) {
                terms.add(part);
            }
            if (part.length() > 2 && containsCjk(part)) {
                for (int i = 0; i + 2 <= part.length(); i++) {
                    String bigram = part.substring(i, i + 2);
                    if (!STOPWORDS.contains(bigram)) {
                        terms.add(bigram);
                    }
                }
            }
        }
        return new ArrayList<>(terms);
    }

    private boolean containsCjk(String s) {
        return s.codePoints().anyMatch(c -> c >= 0x4E00 && c <= 0x9FFF);
    }
}
