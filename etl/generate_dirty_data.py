"""
生成银行场景的“脏数据”用于教学与 ETL 演示。

所有姓名、证件号、手机号、卡号均为程序合成，不对应任何真实客户。
运行：python generate_dirty_data.py
输出：data/raw/customers_raw.csv、transactions_raw.csv、faq_raw.csv
"""
from __future__ import annotations

import csv
import random
from datetime import date, datetime, timedelta
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent
RAW_DIR = BASE_DIR / "data" / "raw"
random.seed(42)

SURNAMES = list("赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜")
GIVEN_NAMES = ["伟", "芳", "娜", "敏", "静", "丽", "强", "磊", "军", "洋", "勇", "艳", "杰", "娟", "涛", "明", "超", "秀英", "霞", "平", "刚", "桂英"]
CITIES = {
    "北京": ["北京", "北京市", "北京 ", "北京市区"],
    "上海": ["上海", "上海市", "沪", "上海 "],
    "广州": ["广州", "广州市", "穗"],
    "深圳": ["深圳", "深圳市", "深"],
    "杭州": ["杭州", "杭州市", "杭"],
    "成都": ["成都", "成都市", "蓉"],
    "南京": ["南京", "南京市", "宁"],
    "武汉": ["武汉", "武汉市", "汉"],
}
BRANCHES = ["营业部", "城东支行", "城西支行", "高新支行", "滨江支行", "科技园支行"]
RISK_LEVELS = ["保守型", "稳健型", "平衡型", "成长型", "进取型"]
GENDERS = ["男", "女", "M", "F", "1", "0", "未知", ""]
CHANNELS = ["手机银行", "APP", "网上银行", "柜面", "ATM", "第三方支付", "微信支付"]
STATUSES = ["成功", "成功 ", "SUCCESS", "失败", "FAILED", "处理中", "已撤销"]
MERCHANTS = ["盒马鲜生", "永辉超市", "星巴克", "中国石化", "京东商城", "美团外卖", "滴滴出行", "国美电器", "屈臣氏", "本地餐饮", "医院挂号", "教育培训", "房产中介", "汽车服务"]

FAQ_BASE = [
    ("银行卡丢失怎么办？", "请立即拨打客服热线或通过手机银行办理挂失，挂失后卡片立即止付。补卡工本费20元/张，约5个工作日寄出。", "银行卡"),
    ("信用卡年费怎么免？", "普卡和金卡当年刷卡满6笔免次年年费；白金卡当年消费满5万元免次年年费。", "信用卡"),
    ("房贷提前还款要预约吗？", "需要提前7个工作日通过手机银行或网点预约，最低还款1万元。", "贷款"),
    ("理财能保本吗？", "理财产品不保本，收益随市场波动，可能损失本金。", "理财"),
    ("手机银行转账限额是多少？", "短信验证码单笔5万元，人脸识别单笔20万元，UKey单笔100万元，日累计最高200万元。", "电子银行"),
    ("征信异议多久处理？", "本行应在收到异议申请之日起20日内完成核查和处理。", "征信"),
    ("存款保险赔多少？", "同一存款人在同一家银行的存款本金和利息合计50万元以内全额偿付。", "存款"),
    ("跨境汇款需要什么材料？", "需提供身份证件、银行卡和汇款用途证明，年度便利化额度为等值5万美元。", "跨境"),
    ("小微企业贷款期限多久？", "流动资金贷款期限一般为1年，最长不超过3年。", "小微企业"),
    ("客户数据可以出境吗？", "客户数据原则上不得出境，确需出境的应进行安全评估并取得客户单独同意。", "数据安全"),
    ("信用卡最低还款怎么算？", "最低还款额为当期账单金额的10%，剩余部分按日利率0.05%计息。", "信用卡"),
    ("二套房首付比例是多少？", "二套住房商业性个人住房贷款最低首付款比例为30%。", "贷款"),
    ("ATM取现手续费多少？", "本行ATM同城取现免手续费，跨行取现每笔2元，境外取现按金额的1%收取。", "银行卡"),
    ("银行卡密码忘了怎么办？", "本人持有效身份证件到任意网点办理密码重置，不能代办。", "银行卡"),
    ("大额存单起点金额是多少？", "个人大额存单起点金额为20万元，期限包括1个月、3个月、6个月、1年、2年、3年。", "存款"),
    ("基金定投可以随时终止吗？", "可以，客户可在手机银行或网点终止定投计划，已持有份额不受影响。", "理财"),
    ("贷款结清后多久解除抵押？", "结清后本行在5个工作日内出具结清证明，并配合办理抵押注销手续。", "贷款"),
    ("网点可以预约办理业务吗？", "可以，通过手机银行“网点预约”选择网点和时段，到店优先办理。", "网点"),
    ("手机号变更怎么办理？", "本人持身份证和银行卡到网点办理，或通过手机银行人脸识别后变更。", "电子银行"),
    ("睡眠账户会被销户吗？", "连续3年无交易且余额为零的账户可能转为睡眠户，客户可到网点激活。", "账户"),
]


def id_card(birth: date, seq: int, valid: bool = True) -> str:
    area = random.choice(["110101", "310101", "440301", "330106", "510107", "320102", "420106"])
    body = f"{area}{birth:%Y%m%d}{seq:03d}"
    weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
    codes = "10X98765432"
    total = sum(int(body[i]) * weights[i] for i in range(17))
    check = codes[total % 11]
    if not valid:
        check = random.choice([c for c in "0123456789X" if c != check])
    return body + check


def phone() -> str:
    prefix = random.choice(["138", "139", "136", "150", "158", "186", "177", "199"])
    return prefix + "".join(random.choice("0123456789") for _ in range(8))


def dirty_phone(value: str) -> str:
    style = random.random()
    if style < 0.15:
        return value[:3] + "-" + value[3:7] + "-" + value[7:]
    if style < 0.25:
        return "+86" + value
    if style < 0.35:
        return " " + value[:3] + " " + value[3:]
    if style < 0.40:
        return value[:-1]
    return value


def dirty_id(value: str) -> str:
    style = random.random()
    if style < 0.12:
        return value[:6] + "********" + value[-4:]
    if style < 0.18:
        return value[:17]
    if style < 0.22:
        return value.replace(value[10], "*")
    return value


def dirty_money(value: float) -> str:
    style = random.random()
    if style < 0.12:
        return f"￥{value:,.2f}"
    if style < 0.22:
        return f"{value:,.2f}"
    if style < 0.27:
        return f" {value:.2f} "
    if style < 0.30:
        return str(-value)
    if style < 0.32:
        return ""
    return f"{value:.2f}"


def dirty_date(value: datetime) -> str:
    style = random.random()
    if style < 0.15:
        return value.strftime("%Y/%m/%d %H:%M")
    if style < 0.25:
        return value.strftime("%Y%m%d%H%M%S")
    if style < 0.30:
        return value.strftime("%Y年%m月%d日")
    if style < 0.33:
        return ""
    return value.strftime("%Y-%m-%d %H:%M:%S")


def make_customers(n: int = 320) -> list[dict]:
    rows = []
    for i in range(n):
        birth = date(random.randint(1955, 2004), random.randint(1, 12), random.randint(1, 28))
        valid = random.random() > 0.18
        cid = f"C{100000 + i}"
        name = random.choice(SURNAMES) + random.choice(GIVEN_NAMES)
        city_key = random.choice(list(CITIES))
        income = round(random.lognormvariate(9.2, 0.55), 2)
        if random.random() < 0.03:
            income = random.choice([-1000, 0, 9_999_999, 500_000])
        rows.append({
            "customer_id": cid,
            "name": name,
            "id_card": dirty_id(id_card(birth, random.randint(1, 999), valid)),
            "phone": dirty_phone(phone()) if random.random() > 0.06 else "",
            "gender": random.choice(GENDERS),
            "birth_date": random.choice([birth.strftime("%Y-%m-%d"), birth.strftime("%Y/%m/%d"), birth.strftime("%Y%m%d"), ""]),
            "city": random.choice(CITIES[city_key]),
            "monthly_income": dirty_money(income),
            "risk_level": random.choice(RISK_LEVELS + ["C1", "C2", "C3", "C4", "C5", ""]),
            "open_date": random.choice([
                (date(2018, 1, 1) + timedelta(days=random.randint(0, 2800))).strftime("%Y-%m-%d"),
                (date(2018, 1, 1) + timedelta(days=random.randint(0, 2800))).strftime("%Y/%m/%d"),
                "",
            ]),
            "branch": random.choice(BRANCHES),
        })
    # 重复客户：同 id，不同写法
    for _ in range(22):
        base = dict(random.choice(rows))
        base["name"] = " " + base["name"] + " "
        base["city"] = base["city"] + " "
        rows.append(base)
    random.shuffle(rows)
    return rows


def make_transactions(customers: list[dict], n: int = 5200) -> list[dict]:
    customer_ids = [c["customer_id"] for c in customers]
    rows = []
    now = datetime(2026, 6, 30, 23, 59, 59)
    for i in range(n):
        cid = random.choice(customer_ids)
        if random.random() < 0.02:
            cid = f"C{900000 + i}"  # 孤儿客户，制造参照完整性问题
        amount = round(random.lognormvariate(5.2, 1.15), 2)
        if random.random() < 0.02:
            amount = random.choice([0, -88.0, 999999.99, 250000])
        txn_time = now - timedelta(minutes=random.randint(0, 180 * 24 * 60))
        if random.random() < 0.01:
            txn_time = now + timedelta(days=random.randint(1, 30))  # 未来时间
        card = "6222" + "".join(random.choice("0123456789") for _ in range(12))
        if random.random() < 0.08:
            card = card[:4] + " " + card[4:8] + " " + card[8:12] + " " + card[12:]
        if random.random() < 0.04:
            card = ""
        rows.append({
            "txn_id": f"T{202600000 + i}",
            "customer_id": cid,
            "card_no": card,
            "amount": dirty_money(amount),
            "merchant": random.choice(MERCHANTS),
            "channel": random.choice(CHANNELS),
            "txn_time": dirty_date(txn_time),
            "status": random.choice(STATUSES),
            "city": random.choice(list(CITIES)),
        })
    # 重复交易
    for _ in range(140):
        rows.append(dict(random.choice(rows)))
    random.shuffle(rows)
    return rows


def make_faq(n_dup: int = 60) -> list[dict]:
    rows = []
    for i in range(420):
        q, a, cat = random.choice(FAQ_BASE)
        if random.random() < 0.12:
            a = ""
        if random.random() < 0.10:
            q = q.replace("？", "").replace("?", "") + " "
        rows.append({
            "faq_id": f"F{1000 + i}",
            "question": q,
            "answer": a,
            "category": random.choice([cat, cat + "业务", cat.lower(), ""]),
            "updated_at": random.choice(["2026-01-01", "2026/03/15", "20260101", ""]),
        })
    for _ in range(n_dup):
        rows.append(dict(random.choice(rows)))
    random.shuffle(rows)
    return rows


def write_csv(path: Path, rows: list[dict]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"written {len(rows):>5} rows -> {path}")


def main() -> None:
    customers = make_customers()
    transactions = make_transactions(customers)
    faq = make_faq()
    write_csv(RAW_DIR / "customers_raw.csv", customers)
    write_csv(RAW_DIR / "transactions_raw.csv", transactions)
    write_csv(RAW_DIR / "faq_raw.csv", faq)


if __name__ == "__main__":
    main()
