"""
银行客户数据清洗 / ETL 流水线（教学版）。

输入：data/raw/*.csv + data/raw/docs/*.md
输出：output/*.csv、docs.jsonl、quality_report.json/md、dq_samples.json

设计原则：
1. 先“体检”再清洗：记录清洗前后的行数、缺失率、重复数、非法值。
2. 每一步只做一件事，并留下可追溯的质量标记（quality_flags）。
3. PII 在落盘前脱敏；原始数据不进入下游。
4. 清洗规则显式、可配置，避免“一拍脑袋 fillna(0)”。

运行：python clean_pipeline.py
"""
from __future__ import annotations

import hashlib
import json
import re
from datetime import datetime
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd

BASE_DIR = Path(__file__).resolve().parent
RAW_DIR = BASE_DIR / "data" / "raw"
DOC_DIR = RAW_DIR / "docs"
OUT_DIR = BASE_DIR / "output"
SEED_DIR = BASE_DIR.parent / "src" / "main" / "resources" / "seed"
NOW = pd.Timestamp("2026-06-30 23:59:59")

CITY_VARIANTS = {
    "北京": ["北京", "北京市", "北京市区", "京"],
    "上海": ["上海", "上海市", "沪"],
    "广州": ["广州", "广州市", "穗"],
    "深圳": ["深圳", "深圳市", "深"],
    "杭州": ["杭州", "杭州市", "杭"],
    "成都": ["成都", "成都市", "蓉"],
    "南京": ["南京", "南京市", "宁"],
    "武汉": ["武汉", "武汉市", "汉"],
}
CITY_MAP = {v: k for k, variants in CITY_VARIANTS.items() for v in variants}
RISK_MAP = {
    "保守型": "保守型", "稳健型": "稳健型", "平衡型": "平衡型", "成长型": "成长型", "进取型": "进取型",
    "C1": "保守型", "C2": "稳健型", "C3": "平衡型", "C4": "成长型", "C5": "进取型",
}
STATUS_MAP = {
    "成功": "成功", "SUCCESS": "成功", "失败": "失败", "FAILED": "失败",
    "处理中": "处理中", "已撤销": "已撤销",
}
CHANNEL_MAP = {
    "手机银行": "手机银行", "APP": "手机银行", "网上银行": "网上银行",
    "柜面": "柜面", "ATM": "ATM", "第三方支付": "第三方支付", "微信支付": "第三方支付",
}
DATE_FORMATS = ("%Y-%m-%d", "%Y/%m/%d", "%Y%m%d", "%Y年%m月%d日")
DATETIME_FORMATS = (
    "%Y-%m-%d %H:%M:%S", "%Y/%m/%d %H:%M", "%Y%m%d%H%M%S",
    "%Y-%m-%d %H:%M", "%Y/%m/%d %H:%M:%S",
)


def clean_text(series: pd.Series) -> pd.Series:
    """去掉首尾空白、全角空格和零宽字符，空串统一为 NaN。"""
    s = series.astype("string").str.replace("\u3000", " ", regex=False).str.replace("\u200b", "", regex=False)
    s = s.str.strip()
    return s.replace({"": pd.NA, "nan": pd.NA, "NULL": pd.NA, "null": pd.NA})


def parse_number(value: Any) -> float | None:
    if value is None or (isinstance(value, float) and np.isnan(value)) or pd.isna(value):
        return None
    s = str(value).strip().replace("￥", "").replace("¥", "").replace(",", "").replace(" ", "")
    if s in ("", "-", "--"):
        return None
    try:
        return float(s)
    except ValueError:
        return None


def parse_date(value: Any, with_time: bool = False) -> pd.Timestamp | None:
    if value is None or pd.isna(value):
        return None
    s = str(value).strip()
    if not s:
        return None
    formats = DATETIME_FORMATS + DATE_FORMATS if with_time else DATE_FORMATS
    for fmt in formats:
        try:
            return pd.Timestamp(datetime.strptime(s, fmt))
        except ValueError:
            continue
    parsed = pd.to_datetime(s, errors="coerce")
    return None if pd.isna(parsed) else pd.Timestamp(parsed)


def valid_id_card(value: Any) -> bool:
    """18 位身份证校验：加权因子 + 校验码。"""
    if value is None or pd.isna(value):
        return False
    s = re.sub(r"\s", "", str(value))
    if not re.fullmatch(r"\d{17}[\dXx]", s):
        return False
    weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
    codes = "10X98765432"
    total = sum(int(s[i]) * weights[i] for i in range(17))
    return s[-1].upper() == codes[total % 11]


def mask_name(value: Any) -> str:
    if value is None or pd.isna(value):
        return ""
    s = str(value).strip()
    if not s:
        return ""
    if len(s) == 1:
        return "*"
    if len(s) == 2:
        return s[0] + "*"
    return s[0] + "*" * (len(s) - 1)


def normalize_phone(value: Any) -> tuple[str, str]:
    """返回 (脱敏手机号, 标准化手机号)；非法时手机号为空。"""
    if value is None or pd.isna(value):
        return "", ""
    digits = re.sub(r"\D", "", str(value))
    if digits.startswith("86") and len(digits) == 13:
        digits = digits[2:]
    if re.fullmatch(r"1[3-9]\d{9}", digits):
        return digits[:3] + "****" + digits[-4:], digits
    return "", ""


def normalize_card(value: Any) -> tuple[str, str]:
    if value is None or pd.isna(value):
        return "", ""
    digits = re.sub(r"\D", "", str(value))
    if len(digits) == 16:
        return digits[:4] + " **** **** " + digits[-4:], digits
    return "", ""


def normalize_city(value: Any) -> str:
    if value is None or pd.isna(value):
        return "未知"
    s = str(value).strip()
    return CITY_MAP.get(s, s if s else "未知")


def normalize_gender(value: Any) -> str:
    if value is None or pd.isna(value):
        return "未知"
    s = str(value).strip().upper()
    if s in ("男", "M", "1"):
        return "男"
    if s in ("女", "F", "0"):
        return "女"
    return "未知"


def normalize_risk(value: Any) -> str:
    if value is None or pd.isna(value):
        return "未知"
    return RISK_MAP.get(str(value).strip(), "未知")


def normalize_status(value: Any) -> str:
    if value is None or pd.isna(value):
        return "未知"
    return STATUS_MAP.get(str(value).strip().upper(), "未知")


def normalize_channel(value: Any) -> str:
    if value is None or pd.isna(value):
        return "未知"
    return CHANNEL_MAP.get(str(value).strip(), "未知")


def add_flag(flags: list[str], condition: bool, flag: str) -> None:
    if condition and flag not in flags:
        flags.append(flag)


def pct(value: float) -> float:
    return round(float(value) * 100, 2)


def null_rates(df: pd.DataFrame, columns: list[str]) -> dict[str, float]:
    result = {}
    for c in columns:
        if c not in df.columns:
            continue
        series = df[c]
        missing = series.isna() | series.astype("string").str.strip().fillna("").eq("")
        result[c] = pct(missing.mean())
    return result


def audit_customers(raw: pd.DataFrame) -> dict[str, Any]:
    df = raw.copy()
    rows_in = len(df)
    for c in df.columns:
        df[c] = clean_text(df[c])

    before = null_rates(df, ["id_card", "phone", "birth_date", "city", "monthly_income", "risk_level"])
    invalid_id = int(sum(not valid_id_card(v) for v in df["id_card"]))
    invalid_phone = int(sum(not normalize_phone(v)[1] for v in df["phone"] if pd.notna(v)))
    invalid_income = int(sum(parse_number(v) is None or parse_number(v) <= 0 for v in df["monthly_income"]))

    df["customer_id"] = df["customer_id"].str.strip()
    df = df.dropna(subset=["customer_id"]).copy()
    dup = int(df.duplicated("customer_id").sum())
    df = df.drop_duplicates("customer_id", keep="last").copy()

    flags: list[list[str]] = []
    for _, row in df.iterrows():
        f: list[str] = []
        id_ok = valid_id_card(row["id_card"])
        phone_masked, phone_digits = normalize_phone(row["phone"])
        income = parse_number(row["monthly_income"])
        birth = parse_date(row["birth_date"])
        if not id_ok:
            add_flag(f, True, "身份证缺失或校验失败")
        if not phone_digits:
            add_flag(f, True, "手机号缺失或格式错误")
        if birth is None:
            add_flag(f, True, "出生日期无法解析")
        if income is None or income <= 0:
            add_flag(f, True, "收入缺失或非正数")
        if row["risk_level"] is pd.NA or normalize_risk(row["risk_level"]) == "未知":
            add_flag(f, True, "风险等级缺失")
        flags.append(f)

    df["quality_flags"] = [";".join(f) for f in flags]
    df["id_card_masked"] = [mask_id(v) if valid_id_card(v) else "" for v in df["id_card"]]
    df["id_card_valid"] = [valid_id_card(v) for v in df["id_card"]]
    phones = [normalize_phone(v) for v in df["phone"]]
    df["phone_masked"] = [p[0] for p in phones]
    df["phone_valid"] = [bool(p[1]) for p in phones]
    df["name_masked"] = [mask_name(v) for v in df["name"]]
    df["gender_std"] = [normalize_gender(v) for v in df["gender"]]
    df["birth_date_std"] = pd.to_datetime([parse_date(v) for v in df["birth_date"]], errors="coerce")
    df["age"] = [int((NOW - b).days // 365) if pd.notna(b) else None for b in df["birth_date_std"]]
    df["city_std"] = [normalize_city(v) for v in df["city"]]
    df["income_raw"] = pd.to_numeric(pd.Series([parse_number(v) for v in df["monthly_income"]], index=df.index), errors="coerce")
    df["risk_level_std"] = [normalize_risk(v) for v in df["risk_level"]]
    df["open_date_std"] = pd.to_datetime([parse_date(v) for v in df["open_date"]], errors="coerce")

    positive = df.loc[df["income_raw"] > 0, "income_raw"]
    cap = float(positive.quantile(0.99)) if len(positive) else 0.0
    df["income_outlier"] = df["income_raw"].apply(lambda x: bool(pd.notna(x) and (x > max(cap * 2, 200_000))))
    df["income_clean"] = df["income_raw"].where(df["income_raw"] > 0)
    df.loc[df["income_outlier"], "income_clean"] = cap
    df["income_clean"] = df["income_clean"].round(2)

    out = pd.DataFrame({
        "customer_id": df["customer_id"],
        "name_masked": df["name_masked"],
        "id_card_masked": df["id_card_masked"],
        "id_card_valid": df["id_card_valid"],
        "phone_masked": df["phone_masked"],
        "phone_valid": df["phone_valid"],
        "gender": df["gender_std"],
        "birth_date": df["birth_date_std"].dt.strftime("%Y-%m-%d"),
        "age": df["age"],
        "city": df["city_std"],
        "monthly_income": df["income_clean"],
        "income_outlier": df["income_outlier"],
        "risk_level": df["risk_level_std"],
        "open_date": df["open_date_std"].dt.strftime("%Y-%m-%d"),
        "branch": df["branch"],
        "quality_flags": df["quality_flags"],
    })
    after = null_rates(out, ["id_card_masked", "phone_masked", "birth_date", "city", "monthly_income", "risk_level"])
    return {
        "data": out,
        "meta": {
            "rows_in": rows_in,
            "rows_out": len(out),
            "duplicates_removed": dup + (rows_in - dup - len(out)),
            "missing_before_pct": before,
            "missing_after_pct": after,
            "invalid": {"id_card": invalid_id, "phone": invalid_phone, "income": invalid_income},
            "pii_masked": {"name": len(out), "id_card": int(out["id_card_masked"].ne("").sum()), "phone": int(out["phone_masked"].ne("").sum())},
            "outliers": {"income": int(out["income_outlier"].sum())},
        },
    }


def mask_id(value: Any) -> str:
    s = re.sub(r"\s", "", str(value))
    if len(s) == 18:
        return s[:6] + "********" + s[-4:]
    return ""


def audit_transactions(raw: pd.DataFrame, customers: pd.DataFrame) -> dict[str, Any]:
    df = raw.copy()
    rows_in = len(df)
    for c in df.columns:
        df[c] = clean_text(df[c])
    before = null_rates(df, ["amount", "txn_time", "card_no", "status", "channel"])

    df["txn_id"] = df["txn_id"].str.strip()
    df = df.dropna(subset=["txn_id"]).copy()
    dup = int(df.duplicated("txn_id").sum())
    df = df.drop_duplicates("txn_id", keep="last").copy()

    df["amount_raw"] = pd.to_numeric(pd.Series([parse_number(v) for v in df["amount"]], index=df.index), errors="coerce")
    df["amount_invalid"] = df["amount_raw"].isna()
    df["txn_type"] = np.where(df["amount_raw"].fillna(0) < 0, "退款", "消费")
    df["amount_abs"] = df["amount_raw"].abs()
    positive = df.loc[df["amount_abs"] > 0, "amount_abs"]
    cap = float(positive.quantile(0.999)) if len(positive) else 0.0
    df["amount_outlier"] = df["amount_abs"].apply(lambda x: bool(pd.notna(x) and x > max(cap * 2, 100_000)))
    df["amount_analysis"] = df["amount_abs"].clip(upper=cap)
    df.loc[df["amount_invalid"], "amount_analysis"] = np.nan

    df["txn_time_std"] = pd.to_datetime([parse_date(v, with_time=True) for v in df["txn_time"]], errors="coerce")
    df["txn_time_invalid"] = df["txn_time_std"].isna()
    df["future_txn"] = df["txn_time_std"].apply(lambda x: bool(pd.notna(x) and x > NOW))
    df["txn_date"] = df["txn_time_std"].dt.strftime("%Y-%m-%d")
    df["txn_hour"] = df["txn_time_std"].dt.hour
    df["is_weekend"] = df["txn_time_std"].dt.day_of_week.isin([5, 6])

    df["status_std"] = [normalize_status(v) for v in df["status"]]
    df["channel_std"] = [normalize_channel(v) for v in df["channel"]]
    cards = [normalize_card(v) for v in df["card_no"]]
    df["card_masked"] = [c[0] for c in cards]
    df["card_valid"] = [bool(c[1]) for c in cards]
    df["customer_id"] = df["customer_id"].str.strip()

    customer_cols = customers[["customer_id", "city", "branch"]].drop_duplicates("customer_id")
    merged = df.merge(customer_cols, on="customer_id", how="left", indicator=True, suffixes=("", "_customer"))
    merged["orphan_customer"] = merged["_merge"].eq("left_only")
    merged = merged.drop(columns=["_merge"])

    flags = []
    for _, row in merged.iterrows():
        f: list[str] = []
        add_flag(f, bool(row["amount_invalid"]), "金额缺失或非法")
        add_flag(f, bool(row["amount_outlier"]), "金额异常值")
        add_flag(f, bool(row["txn_time_invalid"]), "交易时间无法解析")
        add_flag(f, bool(row["future_txn"]), "交易时间在未来")
        add_flag(f, not bool(row["card_valid"]), "卡号缺失或格式错误")
        add_flag(f, bool(row["orphan_customer"]), "客户号不存在")
        add_flag(f, row["status_std"] == "未知", "交易状态未知")
        flags.append(";".join(f))
    merged["quality_flags"] = flags

    out = pd.DataFrame({
        "txn_id": merged["txn_id"],
        "customer_id": merged["customer_id"],
        "card_masked": merged["card_masked"],
        "amount": merged["amount_raw"].round(2),
        "amount_analysis": merged["amount_analysis"].round(2),
        "txn_type": merged["txn_type"],
        "merchant": merged["merchant"],
        "channel": merged["channel_std"],
        "txn_time": merged["txn_time_std"].dt.strftime("%Y-%m-%d %H:%M:%S"),
        "txn_date": merged["txn_date"],
        "txn_hour": merged["txn_hour"],
        "is_weekend": merged["is_weekend"],
        "status": merged["status_std"],
        "customer_city": merged["city"],
        "branch": merged["branch"],
        "orphan_customer": merged["orphan_customer"],
        "quality_flags": merged["quality_flags"],
    })
    after = null_rates(out, ["amount", "txn_time", "card_masked", "status", "channel"])
    return {
        "data": out,
        "meta": {
            "rows_in": rows_in,
            "rows_out": len(out),
            "duplicates_removed": dup + (rows_in - dup - len(out)),
            "missing_before_pct": before,
            "missing_after_pct": after,
            "invalid": {
                "amount": int(out["amount"].isna().sum()),
                "txn_time": int(out["txn_time"].isna().sum()),
                "card_no": int(out["card_masked"].eq("").sum()),
                "status": int(out["status"].eq("未知").sum()),
            },
            "outliers": {"amount": int(merged["amount_outlier"].sum()), "future_time": int(merged["future_txn"].sum())},
            "referential": {"orphan_customer": int(out["orphan_customer"].sum())},
            "pii_masked": {"card_no": int(out["card_masked"].ne("").sum())},
        },
    }


def audit_faq(raw: pd.DataFrame) -> dict[str, Any]:
    df = raw.copy()
    rows_in = len(df)
    for c in df.columns:
        df[c] = clean_text(df[c])
    df["question_norm"] = (df["question"].astype("string")
                           .str.replace(r"[\s？?。！!，,]", "", regex=True)
                           .str.lower())
    before = null_rates(df, ["question", "answer", "category"])
    missing_answer = int(df["answer"].isna().sum())
    df = df.dropna(subset=["question", "answer"]).copy()
    dup = int(df.duplicated("question_norm").sum())
    df = df.drop_duplicates("question_norm", keep="last").copy()
    df["category_std"] = df["category"].fillna("未分类").astype(str).str.replace("业务", "", regex=False).str.strip()
    df["updated_at_std"] = pd.to_datetime([parse_date(v) for v in df["updated_at"]], errors="coerce")
    out = pd.DataFrame({
        "faq_id": df["faq_id"],
        "question": df["question"],
        "answer": df["answer"],
        "category": df["category_std"],
        "updated_at": df["updated_at_std"].dt.strftime("%Y-%m-%d"),
    })
    after = null_rates(out, ["question", "answer", "category"])
    return {
        "data": out,
        "meta": {
            "rows_in": rows_in,
            "rows_out": len(out),
            "duplicates_removed": dup + missing_answer,
            "missing_before_pct": before,
            "missing_after_pct": after,
            "invalid": {"empty_answer": missing_answer},
        },
    }


def parse_front_matter(text: str) -> tuple[dict[str, str], str]:
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    if not text.startswith("---"):
        return {}, text
    parts = text.split("---", 2)
    if len(parts) < 3:
        return {}, text
    meta: dict[str, str] = {}
    for line in parts[1].strip().splitlines():
        if ":" in line:
            k, v = line.split(":", 1)
            meta[k.strip()] = v.strip()
    return meta, parts[2].strip()


def build_docs() -> tuple[list[dict], dict[str, Any]]:
    docs: list[dict] = []
    seen: set[str] = set()
    problems: list[str] = []
    for path in sorted(DOC_DIR.glob("*.md")):
        meta, body = parse_front_matter(path.read_text(encoding="utf-8"))
        doc_id = meta.get("doc_id", "").strip()
        if not doc_id or doc_id in seen:
            problems.append(f"{path.name}: 缺少或重复 doc_id")
            continue
        if not meta.get("title") or not body:
            problems.append(f"{path.name}: 缺少标题或正文")
            continue
        body = re.sub(r"[ \t]+$", "", body, flags=re.MULTILINE)
        body = re.sub(r"\n{3,}", "\n\n", body).strip()
        checksum = hashlib.sha256(body.encode("utf-8")).hexdigest()[:16]
        docs.append({
            "doc_id": doc_id,
            "title": meta.get("title", ""),
            "domain": meta.get("domain", "未分类"),
            "security_level": meta.get("security_level", "内部"),
            "effective_date": meta.get("effective_date", ""),
            "source": meta.get("source", ""),
            "content": body,
            "char_count": len(body),
            "checksum": checksum,
        })
        seen.add(doc_id)
    docs.sort(key=lambda d: d["doc_id"])
    meta = {
        "docs_in": len(list(DOC_DIR.glob("*.md"))),
        "docs_out": len(docs),
        "total_chars": sum(d["char_count"] for d in docs),
        "min_chars": min((d["char_count"] for d in docs), default=0),
        "max_chars": max((d["char_count"] for d in docs), default=0),
        "problems": problems,
    }
    return docs, meta


def write_jsonl(path: Path, rows: list[dict]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8") as f:
        for row in rows:
            f.write(json.dumps(row, ensure_ascii=False) + "\n")


def json_default(value: Any) -> Any:
    if isinstance(value, (np.integer,)):
        return int(value)
    if isinstance(value, (np.floating,)):
        return float(value)
    if isinstance(value, (np.bool_,)):
        return bool(value)
    if isinstance(value, (pd.Timestamp, datetime)):
        return value.isoformat()
    return str(value)


def build_report(customers: dict, transactions: dict, faq: dict, docs_meta: dict) -> dict[str, Any]:
    c = customers["meta"]
    t = transactions["meta"]
    f = faq["meta"]
    summary = {
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "tables": {
            "customers": c,
            "transactions": t,
            "faq": f,
            "documents": docs_meta,
        },
        "summary": {
            "rows_in": c["rows_in"] + t["rows_in"] + f["rows_in"],
            "rows_out": c["rows_out"] + t["rows_out"] + f["rows_out"],
            "issues_fixed": c["duplicates_removed"] + t["duplicates_removed"] + f["duplicates_removed"],
            "pii_masked": sum(c["pii_masked"].values()) + sum(t["pii_masked"].values()),
        },
    }
    return summary


def after_key(col: str) -> str:
    return {"id_card": "id_card_masked", "phone": "phone_masked", "card_no": "card_masked"}.get(col, col)


def write_markdown(report: dict[str, Any], path: Path, samples: dict[str, Any]) -> None:
    c = report["tables"]["customers"]
    t = report["tables"]["transactions"]
    f = report["tables"]["faq"]
    d = report["tables"]["documents"]
    lines = [
        "# 银行数据质量报告",
        "",
        f"> 生成时间：{report['generated_at']}  ",
        "> 数据为程序合成，不含任何真实客户信息。",
        "",
        "## 1. 总览",
        "",
        "| 数据集 | 输入行数 | 输出行数 | 去重/丢弃 | 主要问题 |",
        "| --- | ---: | ---: | ---: | --- |",
        f"| 客户 | {c['rows_in']} | {c['rows_out']} | {c['duplicates_removed']} | 身份证/手机号/收入/风险等级 |",
        f"| 交易 | {t['rows_in']} | {t['rows_out']} | {t['duplicates_removed']} | 金额/时间/卡号/孤儿客户 |",
        f"| FAQ | {f['rows_in']} | {f['rows_out']} | {f['duplicates_removed']} | 重复问题/空答案 |",
        f"| 制度文档 | {d['docs_in']} | {d['docs_out']} | 0 | 元数据完整性/编码 |",
        "",
        f"合计：输入 **{report['summary']['rows_in']}** 行，输出 **{report['summary']['rows_out']}** 行，"
        f"处理问题 **{report['summary']['issues_fixed']}** 处，脱敏 PII **{report['summary']['pii_masked']}** 个字段。",
        "",
        "## 2. 客户数据",
        "",
        "| 字段 | 清洗前缺失率 | 清洗后缺失率 |",
        "| --- | ---: | ---: |",
    ]
    for col in c["missing_before_pct"]:
        lines.append(f"| {col} | {c['missing_before_pct'][col]}% | {c['missing_after_pct'].get(after_key(col), 0)}% |")
    lines += [
        "",
        f"- 身份证校验失败：**{c['invalid']['id_card']}** 条；手机号非法：**{c['invalid']['phone']}** 条；收入非法：**{c['invalid']['income']}** 条",
        f"- 收入异常值（>P99×2 或 >20 万）：**{c['outliers']['income']}** 条，已截断到 P99",
        f"- 姓名/身份证/手机号全部脱敏后再落盘",
        "",
        "## 3. 交易数据",
        "",
        "| 字段 | 清洗前缺失率 | 清洗后缺失率 |",
        "| --- | ---: | ---: |",
    ]
    for col in t["missing_before_pct"]:
        lines.append(f"| {col} | {t['missing_before_pct'][col]}% | {t['missing_after_pct'].get(after_key(col), 0)}% |")
    lines += [
        "",
        f"- 金额非法/缺失：**{t['invalid']['amount']}** 条；时间非法：**{t['invalid']['txn_time']}** 条；卡号非法：**{t['invalid']['card_no']}** 条",
        f"- 金额异常值：**{t['outliers']['amount']}** 条；未来时间：**{t['outliers']['future_time']}** 条",
        f"- 孤儿客户（客户号在主表不存在）：**{t['referential']['orphan_customer']}** 条，已打标但保留，便于追溯",
        "",
        "## 4. 文档知识库",
        "",
        f"- 文档数：**{d['docs_out']}**，总字数：**{d['total_chars']}**，最短 {d['min_chars']} 字，最长 {d['max_chars']} 字",
        f"- 元数据问题：{len(d['problems'])} 个",
        "",
        "## 5. 规则清单（可审计）",
        "",
        "1. 空值与空白：统一 trim、全角空格、零宽字符；空串转 NaN。",
        "2. 主键去重：客户按 customer_id、交易按 txn_id、FAQ 按问题归一化文本。",
        "3. 身份证：18 位正则 + 加权校验码；失败置空并打标。",
        "4. 手机号：去除非数字、去 86 前缀，校验 1[3-9] 开头 11 位。",
        "5. 金额：去货币符号/千分位，负数识别为退款，0/非法置空，P99 截断。",
        "6. 时间：多格式解析，未来时间打标，派生日期/小时/周末。",
        "7. 参照完整性：交易 left join 客户，孤儿客户打标保留。",
        "8. PII：姓名、身份证、手机号、卡号在输出前脱敏。",
        "",
        "## 6. 典型脏数据样例",
        "",
        "```json",
        json.dumps(samples, ensure_ascii=False, indent=2)[:3000],
        "```",
        "",
    ]
    path.write_text("\n".join(lines), encoding="utf-8")


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    SEED_DIR.mkdir(parents=True, exist_ok=True)

    customers_raw = pd.read_csv(RAW_DIR / "customers_raw.csv", dtype=str, keep_default_na=False)
    transactions_raw = pd.read_csv(RAW_DIR / "transactions_raw.csv", dtype=str, keep_default_na=False)
    faq_raw = pd.read_csv(RAW_DIR / "faq_raw.csv", dtype=str, keep_default_na=False)

    customers = audit_customers(customers_raw)
    transactions = audit_transactions(transactions_raw, customers["data"])
    faq = audit_faq(faq_raw)
    docs, docs_meta = build_docs()

    customers["data"].to_csv(OUT_DIR / "customers_clean.csv", index=False, encoding="utf-8-sig")
    transactions["data"].to_csv(OUT_DIR / "transactions_clean.csv", index=False, encoding="utf-8-sig")
    faq["data"].to_csv(OUT_DIR / "faq_clean.csv", index=False, encoding="utf-8-sig")
    pd.DataFrame([{k: v for k, v in d.items() if k != "content"} for d in docs]).to_csv(
        OUT_DIR / "docs_clean.csv", index=False, encoding="utf-8-sig")

    write_jsonl(OUT_DIR / "docs.jsonl", docs)
    write_jsonl(SEED_DIR / "docs.jsonl", docs)

    report = build_report(customers, transactions, faq, docs_meta)
    samples = {
        "customers": customers["data"].loc[customers["data"]["quality_flags"].ne(""), ["customer_id", "quality_flags"]].head(5).to_dict("records"),
        "transactions": transactions["data"].loc[transactions["data"]["quality_flags"].ne(""), ["txn_id", "quality_flags"]].head(5).to_dict("records"),
        "docs_problems": docs_meta["problems"][:5],
    }
    (OUT_DIR / "quality_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2, default=json_default), encoding="utf-8")
    (OUT_DIR / "dq_samples.json").write_text(
        json.dumps(samples, ensure_ascii=False, indent=2, default=json_default), encoding="utf-8")
    write_markdown(report, OUT_DIR / "quality_report.md", samples)

    print("=" * 60)
    print(f"客户：{customers['meta']['rows_in']} -> {customers['meta']['rows_out']}，去重 {customers['meta']['duplicates_removed']}")
    print(f"交易：{transactions['meta']['rows_in']} -> {transactions['meta']['rows_out']}，去重 {transactions['meta']['duplicates_removed']}")
    print(f"FAQ ：{faq['meta']['rows_in']} -> {faq['meta']['rows_out']}，去重 {faq['meta']['duplicates_removed']}")
    print(f"文档：{docs_meta['docs_out']} 篇，共 {docs_meta['total_chars']} 字")
    print(f"报告：{OUT_DIR / 'quality_report.md'}")
    print("=" * 60)


if __name__ == "__main__":
    main()
