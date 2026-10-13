#!/usr/bin/env python3
"""迹学三年财务模型。

读取 assumptions.md 中的假设表（| 键 | 项目 | 取值 | 单位 | 依据类型 | 依据 |），
按月模拟 36 个月的客户、收入、成本与现金流，输出：
  - model_results.json      全部结果
  - plan/data/*.dat         PGFPlots 图表数据
  - plan/numbers.tex        计划书中引用的数字宏
"""
import json
import math
import re
from copy import deepcopy
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MONTHS = 36


def load_assumptions(path=ROOT / "assumptions.md"):
    a = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 6 or not re.fullmatch(r"[a-z][a-z0-9_]*", cells[0]):
            continue
        vals = [float(v) for v in cells[2].replace(",", "").split("/")]
        a[cells[0]] = vals if len(vals) > 1 else vals[0]
    return a


def by_year(v, m):
    """按年取值：m 为 0 起的月序号。"""
    if isinstance(v, list):
        return v[min(m // 12, len(v) - 1)]
    return v


def simulate(a):
    """返回逐月结果列表。门店按年预付；收入按月确认。"""
    rows = []
    cohorts = []          # 每个元素：[剩余客户数, 下次续费月, 年合同额/户]
    cash = a["seed_funding"]
    referral_pool = 0.0
    for m in range(MONTHS):
        y = m // 12
        # ---------- 获客漏斗 ----------
        started = m >= a["sales_start_month"] - 1
        leads_direct = by_year(a["leads_direct"], m) if started else 0
        leads_channel = by_year(a["leads_channel"], m) if started else 0
        active_prev = sum(c[0] for c in cohorts)
        referrals = active_prev * a["referral_rate_month"]
        trials = (leads_direct + leads_channel) * a["conv_lead_trial"] + referrals * a["conv_referral_trial"]
        new_store = trials * by_year(a["conv_trial_paid"], m)
        new_channel_share = 0.0
        if trials > 0:
            new_channel_share = leads_channel * a["conv_lead_trial"] * by_year(a["conv_trial_paid"], m) / new_store if new_store else 0
        seats = by_year(a["seats_per_store"], m)
        contract = (seats * a["price_seat_month"] * 12 + a["base_fee_year"]) * (1 - a["annual_prepay_discount"])
        # ---------- 续费 ----------
        renew_cash = 0.0
        churned = 0.0
        for c in cohorts:
            if c[1] == m:
                kept = c[0] * by_year(a["renewal_rate"], m)
                churned += c[0] - kept
                c[0] = kept
                c[2] = (seats * a["price_seat_month"] * 12 + a["base_fee_year"]) * (1 - a["annual_prepay_discount"])
                renew_cash += kept * c[2]
                c[1] = m + 12
        cohorts.append([new_store, m + 12, contract])
        stores = sum(c[0] for c in cohorts)
        store_rev = sum(c[0] * c[2] / 12 for c in cohorts)
        new_cash = new_store * contract
        # 家长成长报告增值包（规划功能，按上线月起计）
        addon_on = m >= a["addon_launch_month"] - 1
        addon_rev = stores * a["addon_attach"] * a["addon_price_year"] / 12 if addon_on else 0
        # ---------- 高校课程 ----------
        sem_courses = by_year(a["univ_courses_per_sem"], m)
        # 春季 3 月、秋季 9 月开课收款；第 1 个月为 2026 年 11 月
        cal_month = (10 + m) % 12 + 1
        univ_cash = sem_courses * a["univ_students_per_course"] * a["univ_price_student_sem"] if cal_month in (3, 9) else 0
        # 每学期 4 个教学月（3–6 月、9–12 月）平均确认；首个学期从 2027 年春季开始
        teaching = cal_month in (3, 4, 5, 6, 9, 10, 11, 12) and m >= 4
        univ_cash = univ_cash if m >= 4 else 0
        univ_rev = sem_courses * a["univ_students_per_course"] * a["univ_price_student_sem"] / 4 if teaching else 0
        univ_students = sem_courses * a["univ_students_per_course"] if teaching else 0
        revenue = store_rev + addon_rev + univ_rev
        cash_in = new_cash + renew_cash + (addon_rev if addon_on else 0) + univ_cash
        # ---------- 成本 ----------
        active_students = stores * seats * a["active_ratio"] + univ_students
        ai_cost = active_students * a["essays_per_student_month"] * a["tokens_per_essay"] / 1e6 * a["ai_price_per_mtok"]
        cloud = a["cloud_base_month"] * (1 + y * a["cloud_base_growth"]) + stores * a["cloud_per_store_month"]
        payment_fee = cash_in * a["payment_fee_rate"]
        onboarding = new_store * a["onboarding_cost"]
        commission = new_cash * a["sales_commission"] + new_cash * new_channel_share * a["channel_share"]
        cogs = ai_cost + cloud + payment_fee + onboarding
        headcount = by_year(a["headcount"], m)
        salary = by_year(a["salary_month"], m)
        staff = headcount * salary * (1 + a["social_insurance_rate"] * (1 if y > 0 else 0))
        marketing = by_year(a["marketing_month"], m)
        office = by_year(a["office_month"], m)
        rnd = by_year(a["rnd_tools_month"], m)
        opex = staff + marketing + office + rnd + commission
        profit = revenue - cogs - opex
        cash_out = cogs + opex
        funding = a["angel_funding"] if m == a["angel_month"] - 1 else 0
        cash += cash_in - cash_out + funding
        rows.append(dict(
            month=m + 1, leads=leads_direct + leads_channel, referrals=referrals, trials=trials,
            new_stores=new_store, churned=churned, stores=stores, active_students=active_students,
            store_rev=store_rev, addon_rev=addon_rev, univ_rev=univ_rev, revenue=revenue,
            cash_in=cash_in, ai_cost=ai_cost, cloud=cloud, payment_fee=payment_fee,
            onboarding=onboarding, cogs=cogs, staff=staff, marketing=marketing, office=office,
            rnd=rnd, commission=commission, opex=opex, profit=profit, cash=cash,
            acq_spend=marketing + commission + onboarding + by_year(a["sales_staff"], m) * salary,
        ))
    return rows


def summarize(a, rows):
    years = []
    for y in range(3):
        r = rows[y * 12:(y + 1) * 12]
        s = lambda k: sum(x[k] for x in r)
        rev, cogs, opex = s("revenue"), s("cogs"), s("opex")
        years.append(dict(
            year=y + 1, new_stores=s("new_stores"), churned=s("churned"),
            stores_end=r[-1]["stores"], students_end=r[-1]["active_students"],
            store_rev=s("store_rev"), addon_rev=s("addon_rev"), univ_rev=s("univ_rev"),
            revenue=rev, ai_cost=s("ai_cost"), cloud=s("cloud"), cogs=cogs,
            gross_profit=rev - cogs, gross_margin=(rev - cogs) / rev if rev else 0,
            staff=s("staff"), marketing=s("marketing"), commission=s("commission"),
            office=s("office"), rnd=s("rnd"), opex=opex, profit=rev - cogs - opex,
            net_margin=(rev - cogs - opex) / rev if rev else 0,
            cash_in=s("cash_in"), cash_end=r[-1]["cash"], acq_spend=s("acq_spend"),
            leads=s("leads"), referrals=s("referrals"), trials=s("trials"),
        ))
    # 盈亏平衡：首个月度利润 > 0 且此后保持为正
    be = next((x["month"] for i, x in enumerate(rows) if all(z["profit"] > 0 for z in rows[i:])), None)
    cash_be = next((x["month"] for i, x in enumerate(rows) if i > 0 and all(z["cash"] >= rows[i - 1]["cash"] for z in rows[i:i + 3])
                    and all(rows[j]["cash_in"] >= rows[j]["cogs"] + rows[j]["opex"] for j in range(i, MONTHS))), None)
    min_cash = min(x["cash"] for x in rows)
    min_cash_month = min(rows, key=lambda x: x["cash"])["month"]
    # 单位经济（以第 3 年口径）
    y3 = years[2]
    seats = by_year(a["seats_per_store"], 30)
    arpa = (seats * a["price_seat_month"] * 12 + a["base_fee_year"]) * (1 - a["annual_prepay_discount"]) + a["addon_attach"] * a["addon_price_year"]
    per_store_month_cost = (seats * a["active_ratio"] * a["essays_per_student_month"] * a["tokens_per_essay"] / 1e6 * a["ai_price_per_mtok"]
                            + a["cloud_per_store_month"])
    gm_store = 1 - (per_store_month_cost * 12 + arpa * a["payment_fee_rate"]) / arpa
    cac = y3["acq_spend"] / y3["new_stores"]
    churn = 1 - by_year(a["renewal_rate"], 30)
    life_years = min(1 / churn, 5)
    ltv = arpa * gm_store * life_years
    payback_months = cac / (arpa * gm_store / 12)
    unit = dict(arpa=arpa, gross_margin=gm_store, cac=cac, ltv=ltv, ltv_cac=ltv / cac,
                payback_months=payback_months, life_years=life_years,
                ai_cost_per_student_month=a["essays_per_student_month"] * a["tokens_per_essay"] / 1e6 * a["ai_price_per_mtok"],
                cost_per_store_month=per_store_month_cost,
                price_per_student_month=a["price_seat_month"] * (1 - a["annual_prepay_discount"]))
    return dict(years=years, breakeven_month=be, cash_breakeven_month=cash_be,
                min_cash=min_cash, min_cash_month=min_cash_month, unit=unit)


def sensitivity(a):
    base = summarize(a, simulate(a))
    cases = [
        ("价格", "price_seat_month", 0.8, 1.2),
        ("试用转化率", "conv_trial_paid", 0.8, 1.2),
        ("续费率", "renewal_rate", None, None),
        ("AI 成本", "ai_price_per_mtok", 3.0, 0.5),
        ("线索量", "leads_direct", 0.8, 1.2),
    ]
    out = []
    for label, key, lo, hi in cases:
        res = {}
        for tag, f in (("low", lo), ("high", hi)):
            b = deepcopy(a)
            if key == "renewal_rate":
                d = -0.10 if tag == "low" else 0.10
                b[key] = [min(v + d, 0.95) for v in b[key]] if isinstance(b[key], list) else min(b[key] + d, 0.95)
            else:
                b[key] = [v * f for v in b[key]] if isinstance(b[key], list) else b[key] * f
            s = summarize(b, simulate(b))
            res[tag] = dict(y3_profit=s["years"][2]["profit"], y3_revenue=s["years"][2]["revenue"],
                            breakeven=s["breakeven_month"], min_cash=s["min_cash"])
        desc = {"价格": "±20%", "试用转化率": "±20%", "续费率": "±10 个百分点",
                "AI 成本": "×3 / ×0.5", "线索量": "±20%"}[label]
        out.append(dict(label=label, change=desc, **res))
    # AI 成本压力测试：单价翻 10 倍时的毛利率
    b = deepcopy(a); b["ai_price_per_mtok"] *= 10
    s10 = summarize(b, simulate(b))
    return dict(base_y3_profit=base["years"][2]["profit"], cases=out,
                ai_x10_gross_margin_y3=s10["years"][2]["gross_margin"])


def write_outputs(a, rows, summ, sens):
    data = ROOT / "plan" / "data"
    data.mkdir(parents=True, exist_ok=True)
    write_macros(a, summ, sens)
    (ROOT / "model_results.json").write_text(json.dumps(
        dict(assumptions=a, summary=summ, sensitivity=sens, monthly=rows), ensure_ascii=False, indent=2), encoding="utf-8")
    with open(data / "monthly.dat", "w") as f:
        f.write("month stores revenue cost profit cash newstores\n")
        for r in rows:
            f.write(f"{r['month']} {r['stores']:.2f} {r['revenue']/1e4:.3f} {(r['cogs']+r['opex'])/1e4:.3f} "
                    f"{r['profit']/1e4:.3f} {r['cash']/1e4:.3f} {r['new_stores']:.2f}\n")
    with open(data / "yearly.dat", "w") as f:
        f.write("year store addon univ revenue cogs opex profit\n")
        for y in summ["years"]:
            f.write(f"{y['year']} {y['store_rev']/1e4:.2f} {y['addon_rev']/1e4:.2f} {y['univ_rev']/1e4:.2f} "
                    f"{y['revenue']/1e4:.2f} {y['cogs']/1e4:.2f} {y['opex']/1e4:.2f} {y['profit']/1e4:.2f}\n")
    with open(data / "funnel.dat", "w") as f:
        y = summ["years"][2]
        f.write("idx label value\n")
        for i, (lab, v) in enumerate((("线索", y["leads"] + y["referrals"]), ("试用", y["trials"]), ("新签门店", y["new_stores"]))):
            f.write(f"{i} {{{lab}}} {v:.0f}\n")
    with open(data / "tornado.dat", "w") as f:
        f.write("idx label low high\n")
        base = sens["base_y3_profit"]
        for i, c in enumerate(sens["cases"]):
            f.write(f"{i} {{{c['label']}}} {(c['low']['y3_profit']-base)/1e4:.2f} {(c['high']['y3_profit']-base)/1e4:.2f}\n")
    y3 = summ["years"][2]
    with open(data / "cost_y3.dat", "w") as f:
        f.write("label value\n")
        for k, lab in (("staff", "人力"), ("marketing", "市场推广"), ("commission", "销售佣金"),
                       ("ai_cost", "AI 调用"), ("cloud", "云资源"), ("office", "办公"), ("rnd", "研发工具")):
            f.write(f"{{{lab}}} {y3[k]/1e4:.2f}\n")


def fmt_wan(v, d=1):
    return f"{v/1e4:,.{d}f}"


def write_macros(a, summ, sens):
    m = {}
    for y in summ["years"]:
        n = "ABC"[y["year"] - 1]
        m[f"Rev{n}"] = fmt_wan(y["revenue"])
        m[f"StoreRev{n}"] = fmt_wan(y["store_rev"])
        m[f"AddonRev{n}"] = fmt_wan(y["addon_rev"])
        m[f"UnivRev{n}"] = fmt_wan(y["univ_rev"])
        m[f"Cogs{n}"] = fmt_wan(y["cogs"])
        m[f"Opex{n}"] = fmt_wan(y["opex"])
        m[f"Profit{n}"] = fmt_wan(y["profit"])
        m[f"GM{n}"] = f"{y['gross_margin']*100:.1f}"
        m[f"NM{n}"] = f"{y['net_margin']*100:.1f}"
        m[f"Stores{n}"] = f"{round(y['stores_end'])}"
        m[f"NewStores{n}"] = f"{round(y['new_stores'])}"
        m[f"Students{n}"] = f"{round(y['students_end']):,}"
        m[f"CashEnd{n}"] = fmt_wan(y["cash_end"])
        m[f"CashIn{n}"] = fmt_wan(y["cash_in"])
        m[f"AiCost{n}"] = fmt_wan(y["ai_cost"], 2)
        m[f"Cloud{n}"] = fmt_wan(y["cloud"], 2)
        m[f"Staff{n}"] = fmt_wan(y["staff"])
        m[f"Mkt{n}"] = fmt_wan(y["marketing"])
        m[f"Leads{n}"] = f"{round(y['leads']+y['referrals']):,}"
        m[f"Trials{n}"] = f"{round(y['trials']):,}"
        m[f"Refs{n}"] = f"{round(y['referrals']):,}"
        m[f"Churn{n}"] = f"{round(y['churned'])}"
    u = summ["unit"]
    m.update(ARPA=f"{u['arpa']:,.0f}", UnitGM=f"{u['gross_margin']*100:.1f}", CAC=f"{u['cac']:,.0f}",
             LTV=f"{u['ltv']:,.0f}", LTVCAC=f"{u['ltv_cac']:.1f}", Payback=f"{u['payback_months']:.1f}",
             AiPerStudent=f"{u['ai_cost_per_student_month']:.2f}", CostPerStore=f"{u['cost_per_store_month']:.0f}",
             PricePerStudent=f"{u['price_per_student_month']:.2f}", LifeYears=f"{u['life_years']:.1f}",
             BreakEven=str(summ["breakeven_month"]), CashBreakEven=str(summ["cash_breakeven_month"]),
             MinCash=fmt_wan(summ["min_cash"]), MinCashMonth=str(summ["min_cash_month"]),
             Seed=fmt_wan(a["seed_funding"], 0), Angel=fmt_wan(a["angel_funding"], 0), AngelMonth=f"{a['angel_month']:.0f}",
             BaseFee=f"{a['base_fee_year']:,.0f}", AiTenGM=f"{sens['ai_x10_gross_margin_y3']*100:.1f}")
    # 假设中直接引用的数字
    m.update(PriceSeat=f"{a['price_seat_month']:.0f}", Discount=f"{a['annual_prepay_discount']*100:.0f}",
             ConvLT=f"{a['conv_lead_trial']*100:.0f}", ConvTP=f"{a['conv_trial_paid'][0]*100:.0f}",
             ConvTPC=f"{a['conv_trial_paid'][2]*100:.0f}",
             RenewA=f"{a['renewal_rate'][0]*100:.0f}", RenewC=f"{a['renewal_rate'][2]*100:.0f}",
             SeatsA=f"{a['seats_per_store'][0]:.0f}", SeatsC=f"{a['seats_per_store'][2]:.0f}",
             AddonPrice=f"{a['addon_price_year']:,.0f}", AddonAttach=f"{a['addon_attach']*100:.0f}",
             UnivPrice=f"{a['univ_price_student_sem']:.0f}", UnivStu=f"{a['univ_students_per_course']:.0f}",
             UnivCA=f"{a['univ_courses_per_sem'][0]:.0f}", UnivCC=f"{a['univ_courses_per_sem'][2]:.0f}",
             LeadsMonA=f"{a['leads_direct'][0]:.0f}", LeadsMonC=f"{a['leads_direct'][2]+a['leads_channel'][2]:.0f}",
             RefRate=f"{a['referral_rate_month']*100:.1f}", TokPerEssay=f"{a['tokens_per_essay']/1e3:.0f}",
             EssaysPerMonth=f"{a['essays_per_student_month']:.0f}", AiPrice=f"{a['ai_price_per_mtok']:.1f}",
             HeadA=f"{a['headcount'][0]:.0f}", HeadC=f"{a['headcount'][2]:.0f}",
             TrialDays=f"{a['trial_days']:.0f}")
    cpe = a["tokens_per_essay"] / 1e6 * a["ai_price_per_mtok"]
    m.update(CostPerEssay=f"{cpe:.2f}", AiShareRevC=f"{summ['years'][2]['ai_cost']/summ['years'][2]['revenue']*100:.1f}",
             StoreContract=f"{(a['seats_per_store'][2]*a['price_seat_month']*12+a['base_fee_year'])*(1-a['annual_prepay_discount']):,.0f}")
    # 市场容量
    tam_n = a["tam_institutions"] * a["writing_share"]
    sam_n = tam_n * a["sam_share"]
    arpa = summ["unit"]["arpa"]
    m.update(TamN=f"{tam_n:,.0f}", SamN=f"{sam_n:,.0f}", TamV=f"{tam_n*arpa/1e8:.1f}", SamV=f"{sam_n*arpa/1e4:,.0f}",
             SomShare=f"{summ['years'][2]['stores_end']/sam_n*100:.1f}", Inst=f"{a['tam_institutions']/1e4:.0f}")
    # 典型门店投入产出
    contract = (a["seats_per_store"][1] * a["price_seat_month"] * 12 + a["base_fee_year"]) * (1 - a["annual_prepay_discount"])
    gain_renew = a["store_students"] * a["store_renewal_uplift"] * a["store_fee_student_year"]
    gain_trial = a["store_trials_month"] * 12 * a["store_trial_uplift"] * a["store_fee_student_year"]
    m.update(StStudents=f"{a['store_students']:.0f}", StFee=f"{a['store_fee_student_year']:,.0f}",
             StRenew=f"{a['store_renewal_base']*100:.0f}", StRenewUp=f"{a['store_renewal_uplift']*100:.0f}",
             StTrials=f"{a['store_trials_month']:.0f}", StTrialConv=f"{a['store_trial_conv']*100:.0f}",
             StTrialUp=f"{a['store_trial_uplift']*100:.0f}", StHours=f"{a['store_teacher_hours_saved']:.0f}",
             StContract=f"{contract:,.0f}", StGainRenew=f"{gain_renew:,.0f}", StGainTrial=f"{gain_trial:,.0f}",
             StGain=f"{gain_renew+gain_trial:,.0f}", StROI=f"{(gain_renew+gain_trial)/contract:.1f}",
             StSeats=f"{a['seats_per_store'][1]:.0f}")
    # 运行实例
    pilot_cost = a["pilot_tokens_month"] / 1e6 * a["ai_price_per_mtok"]
    m.update(PiServer=f"{a['pilot_server_month']:.0f}", PiCalls=f"{a['pilot_ai_calls_month']:,.0f}",
             PiTokens=f"{a['pilot_tokens_month']/1e4:,.0f}", PiAiCost=f"{pilot_cost:.0f}",
             PiPerCall=f"{pilot_cost/a['pilot_ai_calls_month']*100:.1f}")
    summ["market"] = dict(tam_n=tam_n, sam_n=sam_n, tam_value=tam_n * arpa, sam_value=sam_n * arpa)
    summ["store_case"] = dict(contract=contract, gain_renew=gain_renew, gain_trial=gain_trial,
                              roi=(gain_renew + gain_trial) / contract)
    summ["pilot"] = dict(ai_cost_month=pilot_cost)
    with open(ROOT / "plan" / "data" / "store_case.dat", "w") as f:
        f.write("label value\n{年费合同} %.0f\n{续费率提升增收} %.0f\n{试听转化提升增收} %.0f\n" % (contract, gain_renew, gain_trial))
    for k in ("rnd", "mkt", "ops", "reserve"):
        m[f"Use{k.capitalize()}"] = f"{a['use_'+k]*100:.0f}"
        m[f"Use{k.capitalize()}Amt"] = fmt_wan(a["angel_funding"] * a["use_" + k], 1)
    for c, k in zip(sens["cases"], ["Price", "Conv", "Renew", "Ai", "Leads"]):
        m[f"Sens{k}Low"] = fmt_wan(c["low"]["y3_profit"])
        m[f"Sens{k}High"] = fmt_wan(c["high"]["y3_profit"])
        m[f"Sens{k}BELow"] = str(c["low"]["breakeven"])
        m[f"Sens{k}BEHigh"] = str(c["high"]["breakeven"])
    lines = ["% 由 output/model.py 自动生成，请勿手改"]
    for k, v in m.items():
        lines.append(f"\\newcommand{{\\n{k}}}{{{v}}}")
    (ROOT / "plan" / "numbers.tex").write_text("\n".join(lines) + "\n", encoding="utf-8")


def main():
    a = load_assumptions()
    rows = simulate(a)
    summ = summarize(a, rows)
    sens = sensitivity(a)
    write_outputs(a, rows, summ, sens)
    for y in summ["years"]:
        print(f"Y{y['year']}: 门店 {y['stores_end']:.0f}  收入 {y['revenue']/1e4:.1f} 万  "
              f"毛利率 {y['gross_margin']*100:.1f}%  利润 {y['profit']/1e4:.1f} 万  期末现金 {y['cash_end']/1e4:.1f} 万")
    print("盈亏平衡月:", summ["breakeven_month"], " 最低现金:", round(summ["min_cash"] / 1e4, 1), "万 @", summ["min_cash_month"])
    print("单位经济:", {k: round(v, 2) for k, v in summ["unit"].items()})
    for c in sens["cases"]:
        print(c["label"], c["change"], round(c["low"]["y3_profit"] / 1e4, 1), round(c["high"]["y3_profit"] / 1e4, 1),
              c["low"]["breakeven"], c["high"]["breakeven"])


if __name__ == "__main__":
    main()


def write_appendix_table(path=ROOT / "assumptions.md", out=ROOT / "plan" / "data" / "assumptions_table.tex"):
    """把假设表转为附录 longtable（团队估计与仿真项用红色标注取值）。"""
    esc = lambda t: (t.replace("\\", "").replace("&", "\\&").replace("%", "\\%").replace("_", "\\_")
                     .replace("#", "\\#").replace("~", "\\textasciitilde{}"))
    rows = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("## "):
            rows.append(f"\\multicolumn{{4}}{{l}}{{\\bfseries\\color{{jxgreen}} {esc(line[3:].strip())}}} \\\\")
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 6 or not re.fullmatch(r"[a-z][a-z0-9_]*", cells[0]):
            continue
        _, name, val, unit, kind, basis = cells[:6]
        basis = re.sub(r"（?(https?://[^\s）)，；]+)）?", lambda m: f"\\url{{{m.group(1)}}}", basis)
        parts = re.split(r"(\\url\{[^}]*\})", basis)
        basis = "".join(p if p.startswith("\\url") else esc(p) for p in parts)
        v = esc(val) + " " + esc(unit)
        if "仿真" in kind or kind.startswith("团队估计"):
            v = f"\\simv{{{v}}}" if "仿真" in kind else v
        rows.append(f"{esc(name)} & {v} & {esc(kind.replace('（仿真）', ''))} & {basis} \\\\")
    head = ("{\\scriptsize\\renewcommand{\\arraystretch}{1.15}\n"
            "\\begin{longtable}{>{\\raggedright\\arraybackslash}p{3.0cm}>{\\raggedright\\arraybackslash}p{2.2cm}"
            ">{\\raggedright\\arraybackslash}p{1.9cm}>{\\raggedright\\arraybackslash}p{7.0cm}}\n"
            "\\toprule\n\\bfseries 项目 & \\bfseries 取值 & \\bfseries 依据类型 & \\bfseries 依据 \\\\ \\midrule\n\\endhead\n")
    out.write_text(head + "\n".join(rows) + "\n\\bottomrule\n\\end{longtable}}\n", encoding="utf-8")


write_appendix_table()
