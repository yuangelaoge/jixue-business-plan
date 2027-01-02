<div align="center">

<p>
  <img src="03-产品截图/logo.png" width="128" height="128" alt="JIXUE Logo" />
</p>

<h1>JIXUE (迹学)</h1>

<p>
  <strong>English</strong> &nbsp;|&nbsp; <a href="README_ZH.md">简体中文</a>
</p>

<p>
  <strong>Traceable Process-Based Compliant Writing &amp; Education Operations Platform</strong>
</p>

<p>
  <code>WRITE · TRACE · GROW</code>
</p>

<p>
  <img src="https://img.shields.io/badge/🏆%20Jingguan%20Cup-First%20Prize%20(3rd%20%2F%20140%20Teams)-D97706?style=for-the-badge" alt="First Prize" />
  <img src="https://img.shields.io/badge/🏆%202026%20China%20Collegiate%20Computing%20Contest-Provincial%20Award-B45309?style=for-the-badge" alt="Provincial Award" />
</p>

<p>
  <a href="http://42.121.118.102"><img src="https://img.shields.io/badge/🌐%20Live%20Site%20%26%20Interactive%20Lab-42.121.118.102-10B981?style=flat-square" alt="Live Website" /></a>
  <a href="http://42.121.118.102/login"><img src="https://img.shields.io/badge/🚀%20Live%20System-Login%20Demo-0EA5E9?style=flat-square" alt="Live System" /></a>
  <img src="https://img.shields.io/badge/Frontend-React%2018%20%7C%20TypeScript%20%7C%20Tiptap-61DAFB?style=flat-square&logo=react&logoColor=black" alt="Frontend" />
  <img src="https://img.shields.io/badge/Backend-Spring%20Boot%203%20%7C%20Java%2017-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Backend" />
  <img src="https://img.shields.io/badge/Data-PostgreSQL%20%7C%20Redis%20%7C%20Flyway-4169E1?style=flat-square&logo=postgresql&logoColor=white" alt="Database" />
</p>

<p>
  <a href="#-awards--validation">Awards &amp; Validation</a> •
  <a href="#-live-demo">Live Demo</a> •
  <a href="#-paradigm-shift">Paradigm Shift</a> •
  <a href="#-core-engine--architecture">Architecture</a> •
  <a href="#-screenshots">Screenshots</a> •
  <a href="#-repository-layout">Layout</a>
</p>

</div>

---

## 🏆 Awards &amp; Validation

> [!IMPORTANT]
> **Awarded in two academic &amp; innovation competitions and validated across two public-network deployment rounds plus live university course pilots:**
>
> - 🥇 **Jingguan Cup — First Prize** (Ranked **3rd out of 140** teams)
> - 🏅 **2026 China Collegiate Computing Contest — Provincial Award**

| Dimension | Verified Results |
| :--- | :--- |
| **Automated Testing** | **205** backend regression tests passing · **20** frontend automated tests passing · **11** end-to-end public-network checks passing |
| **Reliability &amp; Responsive UI** | **120ms** multi-model automatic failover · **390px–1920px** mobile/tablet/desktop layout · Flyway `V1–V7` (25 tables) |
| **Real Classroom Pilot** | Deployed in **multiple Southwest University courses** across Student, Teacher, and Admin workflows |

---

## 🌐 Live Demo

| Entry | URL | Highlights |
| :--- | :--- | :--- |
| **Showcase &amp; Interactive Lab** | [http://42.121.118.102](http://42.121.118.102) | Paradigm slider comparison · Live writing trace sandbox · 6-stage pipeline &amp; multi-model failover simulator · ROI calculator |
| **Live Application Login** | [http://42.121.118.102/login](http://42.121.118.102/login) | **Student** (focused writing + process trace), **Teacher** (process review + 7-dimension analytics), **Admin** (courses &amp; RBAC) |

---

## 💡 Paradigm Shift

Instead of error-prone post-hoc AI probability detectors, JIXUE silently records typing cadence, edits, version snapshots, citations, and teacher-controlled AI assistance every 2 seconds to build a replayable **writing process record**:

| Dimension | Post-Hoc AIGC Detection | **JIXUE Process Recording** |
| :--- | :--- | :--- |
| **Evidence** | Final text only; controversial probability score | Silent **2-second** snapshots, full revision trail, and sentence-level character offset mapping |
| **Philosophy** | Adversarial screening (high false-positive risk) | **Constructive proof of effort** — teachers hold final judgment; zero automatic accusations |
| **AI Governance** | Blanket ban or guesswork | Separates **controlled AI assistance** (outline / structure / polish / rewrite / summary) from sudden pastes and cross-checks declarations |
| **Business Model** | Pay-per-check transactional usage | **Per-student subscription**: trial conversion reports, verifiable originality, and transparent learning archives |

```mermaid
flowchart LR
    A["🎯 Trial Conversion<br/>Instant Process Report"] --> B["✍️ Teaching Delivery<br/>2s Trace + 6 Rules + AI Review"]
    B --> C["📈 Family-School Trust<br/>Visual Writing Growth Archive"]
    C --> D["🔁 Renewal &amp; Referrals<br/>Term Data Drives Retention"]
```

---

## ⚙️ Core Engine &amp; Architecture

### 6-Stage Persistent Analysis Pipeline

```mermaid
flowchart LR
    S1["01 Persistent Queue<br/>PostgreSQL + Row Lock"] --> S2["02 Bundle Assembly<br/>Event Stream + Myers Diff"]
    S2 --> S3["03 6-Rule Evaluation<br/>jieba + 8-Char Fingerprints"]
    S3 --> S4["04 Sentence Localization<br/>Exact Offset Mapping"]
    S4 --> S5["05 Guided Follow-Up<br/>Multi-Model Style &amp; Risk Analysis"]
    S5 --> S6["06 Atomic Publish<br/>Optimistic Lock + Idempotency"]
```

### 6 Explainable Process Rules

| Rule ID | Dimension | Weight | Purpose |
| :---: | :--- | :---: | :--- |
| **R-01** | Short-Window Surge | `0.26` | Detects abrupt large-block text injection spikes |
| **R-02** | Deadline Rush | `0.16` | Detects concentrated last-minute submission bursts |
| **R-03** | Version Jump | `0.14` | Measures structural discontinuities via snapshot Diff &amp; Levenshtein edit ratio |
| **R-04** | Low-Edit Paste / AI | `0.18` | Tracks how much pasted or AI-assisted text was actually revised |
| **R-05** | Declaration Mismatch | `0.14` | Cross-checks student AI usage declarations against server-side call logs |
| **R-06** | Style Shift | `0.12` | Detects paragraph-level stylistic shifts using 8-char fingerprints |

### Tech Stack &amp; Multi-Model Failover

| Layer | Technologies |
| :--- | :--- |
| **Frontend** | React 18 · TypeScript · Vite · Ant Design 5 · Tiptap Editor · ECharts |
| **Backend** | Spring Boot 3 · Java 17 · PostgreSQL · Redis · Flyway |
| **AI Gateway** | Primary + backup **120ms failover** (DeepSeek / SiliconFlow + iFlytek Spark MaaS teacher analysis) |
| **Deployment** | Ubuntu / Debian · Nginx reverse proxy · systemd services |

---

## 🖼️ Screenshots

Captured from the live production environment (full-resolution originals in [`03-产品截图/`](03-产品截图)):

<table>
  <tr>
    <th width="33%">Homepage</th>
    <th width="33%">Student · Dashboard</th>
    <th width="33%">Student · Writing Space</th>
  </tr>
  <tr>
    <td><a href="03-产品截图/01-首页.jpg"><img src="03-产品截图/01-首页.jpg" alt="Homepage" width="100%" /></a></td>
    <td><a href="03-产品截图/02-学生端工作台.jpg"><img src="03-产品截图/02-学生端工作台.jpg" alt="Student Dashboard" width="100%" /></a></td>
    <td><a href="03-产品截图/03-学生端写作空间.jpg"><img src="03-产品截图/03-学生端写作空间.jpg" alt="Writing Space" width="100%" /></a></td>
  </tr>
  <tr>
    <th>Teacher · Process Review</th>
    <th>Teacher · Analytics</th>
    <th>Admin · Course Management</th>
  </tr>
  <tr>
    <td><a href="03-产品截图/04-教师端过程复核.jpg"><img src="03-产品截图/04-教师端过程复核.jpg" alt="Process Review" width="100%" /></a></td>
    <td><a href="03-产品截图/05-教师端学情报表.jpg"><img src="03-产品截图/05-教师端学情报表.jpg" alt="Analytics" width="100%" /></a></td>
    <td><a href="03-产品截图/06-管理端课程管理.jpg"><img src="03-产品截图/06-管理端课程管理.jpg" alt="Course Management" width="100%" /></a></td>
  </tr>
</table>

---

## 📂 Repository Layout

| Directory | Contents |
| :--- | :--- |
| [`01-项目说明/`](01-项目说明) | Architecture docs, local validation guide, deployment manual, submission workflow &amp; analysis recovery |
| [`02-验证记录/`](02-验证记录) | Reliability loop logs and two rounds of public-network verification reports |
| [`03-产品截图/`](03-产品截图) | 6 production screenshots plus `390 / 628 / 1280px` responsive captures |
| [`04-源码/`](04-源码) | React/TypeScript frontend, Spring Boot 3 Java backend, and Flyway SQL migrations |
| [`output/`](output) | Financial model scripts, assumptions, and market research materials |

> [!TIP]
> For local development and server deployment instructions, see [`01-项目说明/README.md`](01-项目说明/README.md) and [`01-项目说明/deployment.md`](01-项目说明/deployment.md).

---

<div align="center">
  <sub>Southwest University Interdisciplinary Full-Stack Team · <strong>JIXUE</strong> · Making Every Real Thought Traceable</sub>
</div>
