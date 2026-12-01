<p align="center"><img src="assets/hero.svg" alt="UniStudy" width="100%"></p>

# UniStudy — архитектура және жұмыс принципі

![Java](https://img.shields.io/badge/Java-17%2B-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.8-6DB33F) ![SQLite](https://img.shields.io/badge/SQLite-3-003B57) ![Android](https://img.shields.io/badge/Android-Java%20%2B%20XML-3DDC84) ![Web](https://img.shields.io/badge/Web-vanilla%20JS-F7DF1E) ![Hosting](https://img.shields.io/badge/HTTPS-Tailscale%20Funnel-4B8BBE)

UniStudy — студент, оқытушы және әкімшіге арналған оқу платформасы. **Бір Java сервері**, **бір SQLite базасы** және одан дерек алатын **екі клиент**: Android қолданбасы (Java + XML) мен сол сервердің ішінен берілетін **веб-нұсқа**. Браузерде, iPhone-да немесе APK-да жасалған аккаунт, жүктелген файл, жіберілген жауап және қойылған баға — бәрі бір серверде сақталады және басқа клиентте бірден көрінеді.

> Скриншоттар жасанды демо-деректермен түсірілген (`demo-admin`, `demo-teacher`, `demo-student`). Нақты студенттердің деректері репозиторийде жоқ.

## Мазмұны

1. [Қысқаша: негізгі шешімдер](#1-қысқаша-негізгі-шешімдер)
2. [Жүйе контексі және компоненттер](#2-жүйе-контексті-және-компоненттер)
3. [Сервер: модульдер мен қабаттар](#3-сервер-модульдер-мен-қабаттар)
4. [Деректер моделі](#4-деректер-моделі)
5. [Негізгі сценарийлер (sequence)](#5-негізгі-сценарийлер-sequence)
6. [Аутентификация және қауіпсіздік](#6-аутентификация-және-қауіпсіздік)
7. [Файлдар](#7-файлдар)
8. [Бағалау: баллдар қалай есептеледі](#8-бағалау-баллдар-қалай-есептеледі)
9. [Клиенттер: Android және веб](#9-клиенттер-android-және-веб)
10. [Қолданбаны экран бойынша шолу](#10-қолданбаны-экран-бойынша-шолу)
11. [Орналастыру және пайдалану](#11-орналастыру-және-пайдалану)
12. [Тестілеу](#12-тестілеу)
13. [Шектеулер мен даму бағыты](#13-шектеулер-мен-даму-бағыты)
14. [Репозиторий құрылымы](#14-репозиторий-құрылымы)

---

## 1. Қысқаша: негізгі шешімдер

| Шешім | Неге |
|---|---|
| **Бір сервер — бір дерек көзі.** Android да, веб те бір REST API-ге (`/api`) қосылады. | Екі клиенттің деректері ешқашан алшақтамайды; бір рет жазылған логика (құқықтар, мерзім, баға) екі жерде де бірдей жұмыс істейді. |
| **Веб сервердің ішінде.** Статикалық файлдар Spring Boot jar-ының ішінде (`static/`). | Бөлек хостинг, CORS және екінші деплой қажет емес; веб `fetch('/api/...')` қатысты жолмен жұмыс істейді. |
| **Барлық құқық сервер жағында.** Клиенттегі жасырылған түйме қауіпсіздік болып есептелмейді. | Клиентті айналып өтуге болмайды; рөлді, иелікті және мерзімді сервер тексереді. |
| **SQLite + файлдық қойма.** Дерек — бір `.db` файл, файлдар — SHA-256 атаулы. | Орнату мен резервтеу қарапайым; бір университеттік топ көлемі үшін жеткілікті. |
| **Токендер — тек хэшпен.** Базада шикі токен жоқ. | База ағып кетсе де сессияны ұрлауға болмайды. |
| **Баллдар серверде есептеледі.** | Android мен веб әрқашан бірдей нәтиже көрсетеді; формула бір жерде. |
| **Тұрақты тегін HTTPS — Tailscale Funnel.** | Серверге кез келген желіден (iPhone, ноутбук, APK) бірдей мекенжаймен кіруге болады. |

## 2. Жүйе контексті және компоненттер

<p align="center"><img src="assets/architecture.svg" alt="UniStudy архитектурасы (анимация)" width="100%"></p>

Жоғарыдағы схемада сұраулар (жасыл нүктелер) клиенттерден Tailscale Funnel арқылы серверге барады, ал сервер SQLite-пен және файл қоймасымен жұмыс істейді (көк нүктелер). Төмендегі диаграмма сол құрылымның мәтіндік нұсқасы.

```mermaid
flowchart LR
  subgraph Users["Пайдаланушылар"]
    S([Студент])
    T([Оқытушы])
    A([Әкімші])
  end
  subgraph Clients["Клиенттер"]
    APK["Android APK<br/>Java + XML · OkHttp"]
    WEB["Веб-клиент<br/>HTML · CSS · JS"]
  end
  S --> APK & WEB
  T --> APK & WEB
  A --> APK & WEB
  APK -- "HTTPS · JSON /api" --> FUN
  WEB -- "HTTPS · JSON /api" --> FUN
  FUN["Tailscale Funnel<br/>TLS · тұрақты мекенжай"] --> API
  subgraph Host["Сервер компьютері"]
    API["Spring Boot 3.5<br/>REST API + статикалық веб"]
    DB[("SQLite<br/>unistudy.db")]
    FS[("Файлдар<br/>storage/files/‹sha256›")]
    API --> DB
    API --> FS
  end
```

Бір процесс екі рөл атқарады: `/api/**` — JSON API, `/` және `/app.js`, `/app.css`, `/parity.css` — веб-клиент. Сондықтан барлық клиент **бір мекенжайға** қосылады: `https://desktop-pi67gp5.tailc1ea73.ts.net`.

| Клиент | Мекенжай | Дерек көзі |
|---|---|---|
| Android APK | әдепкі — жоғарыдағы HTTPS-мекенжай (`Api.defaultEndpoint()`); «Сервер баптауы» арқылы ауыстырылады | ортақ сервер |
| iPhone / ноутбук браузері | сол HTTPS-мекенжай | ортақ сервер |
| Android эмуляторы | `http://10.0.2.2:8000` | жергілікті сервер |

## 3. Сервер: модульдер мен қабаттар

```mermaid
flowchart TB
  REQ["HTTP сұрауы"] --> WH["WebHeaders<br/>CSP · nosniff · no-store"]
  WH --> CTRL
  subgraph CTRL["Контроллерлер (@RestController, /api)"]
    AU["Auth"]
    AC["Academy"]
    FA["FilesApi"]
    GB["Gradebook"]
    SC["Schedule"]
  end
  CTRL --> VAL["Input · ApiError<br/>валидация, қате форматы"]
  CTRL --> DOM["Домен ережелері<br/>GradeCalculation · GradeMerge57<br/>SubmissionDeadline"]
  CTRL --> ST["Store<br/>SQL · ағымдағы пайдаланушы · құқықтар"]
  FA --> BL["Blobs<br/>файл жүктеу/жою"]
  ST --> DB[("SQLite")]
  BL --> FS[("Файл қоймасы")]
```

| Файл (`server/src/main/java/kz/unistudy/`) | Міндеті |
|---|---|
| `Application` | Spring Boot бастапқы нүктесі |
| `Auth` | кіру, жаңарту, шығу, тіркелу, құпиясөз, әкімші пайдаланушы басқаруы |
| `Academy` | топтар, пәндер, материалдар мен тапсырмалар (CRUD) |
| `FilesApi`, `Blobs` | материал мен студент жұмысы файлдары: жүктеу, жүктеп алу, жою |
| `Gradebook`, `GradeCalculation`, `GradeMerge57` | апталық журнал, бағалау, қорытынды есептеу |
| `Schedule` | кесте: күн, топ, аудитория, оқытушы, қақтығыс тексеру |
| `SubmissionDeadline` | тапсыру мерзімін сервер уақытымен тексеру (`Asia/Qyzylorda`) |
| `Store` | SQL көмекшілері, ағымдағы пайдаланушы, `staff()/admin()` құқықтары |
| `WebHeaders` | қауіпсіздік тақырыптары: CSP, `nosniff`, `Referrer-Policy`, API үшін `no-store` |
| `Input`, `ApiError` | кіріс деректерін валидациялау, қате форматы |

Қосымша: `Gradebook`-тегі бағаны сақтау нұсқа нөмірімен қорғалған (optimistic locking), ал бірнеше SQL өзгерісі бір транзакцияға біріктіріледі.

## 4. Деректер моделі

```mermaid
erDiagram
  GROUPS ||--o{ USERS : "group_id"
  USERS ||--o{ AUTH_SESSIONS : "user_id"
  SUBJECTS ||--o{ MATERIALS : "subject_id"
  MATERIALS ||--o{ ATTACHMENTS : "material_id"
  MATERIALS ||--o{ SUBMISSIONS : "material_id"
  USERS ||--o{ SUBMISSIONS : "student_id"
  SUBMISSIONS ||--o{ SUBMISSION_FILES : "submission_id"
  SUBJECTS ||--o{ ASSESSMENTS : "subject_id"
  GROUPS ||--o{ ASSESSMENTS : "group_id"
  ASSESSMENTS ||--o{ GRADE_ENTRIES : "assessment_id"
  USERS ||--o{ GRADE_ENTRIES : "student_id"
  SUBJECTS ||--o{ SCHEDULE : "subject_id"
  GROUPS ||--o{ SCHEDULE : "group_id"
  USERS ||--o{ SCHEDULE : "teacher_id"
  USERS {
    int id PK
    string username UK
    string password_hash
    string role "student|teacher|admin"
    bool active
    bool approved
    int auth_version
  }
  MATERIALS {
    int id PK
    string kind "lecture|note|guide|exam|lab|sro"
    string section "resource|assignment"
    int week
    string deadline
    json group_ids
    bool published
  }
  SUBMISSIONS {
    int id PK
    int material_id FK
    int student_id FK
    string text
  }
  ASSESSMENTS {
    int id PK
    int week
    string kind
    int version
  }
  GRADE_ENTRIES {
    int assessment_id PK
    int student_id PK
    string value "0-100 | NP"
  }
```

- `UNIQUE(material_id, student_id)` — бір студентке бір тапсырмаға бір жауап жолы; жаңа жіберу сол жолды жаңартады.
- Пәннің оқытушылары мен топтары (`subjects.group_ids`, `teacher_ids`) және материалдың топтары — JSON тізімдері.
- `ON DELETE CASCADE`: материал жойылса, оның файлдары мен жауаптары да жойылады.
- Қосымша кестелер: `grade_components` (РК1, РК2, емтихан), `grade_audit` (баға өзгерісі тарихы), `grade_merge_archive`, `schema_migrations`.

## 5. Негізгі сценарийлер (sequence)

### 5.1 Кіру және токенді жаңарту

```mermaid
sequenceDiagram
  autonumber
  participant C as Клиент (APK / браузер)
  participant A as Auth
  participant DB as SQLite
  C->>A: POST /api/auth/login {username, password}
  A->>DB: пайдаланушыны табу
  A->>A: Argon2 тексеру · active, approved
  A->>DB: auth_sessions ← хэштер (access 15 мин, refresh 30 күн)
  A-->>C: access_token, refresh_token, user
  Note over C: әр сұрауда: Authorization: Bearer ‹access›
  C->>A: POST /api/auth/refresh {refresh_token}
  A->>DB: refresh хэші мен auth_version тексеру
  A-->>C: жаңа токен жұбы
```

### 5.2 Студент жұмыс жібереді, оқытушы көреді және бағалайды

```mermaid
sequenceDiagram
  autonumber
  actor S as Студент
  actor T as Оқытушы
  participant API as Сервер
  participant FS as Файл қоймасы
  S->>API: PUT /materials/{id}/submission {text}
  API->>API: SubmissionDeadline.requireOpen() · құқық
  API-->>S: submission (upsert)
  S->>API: POST /submissions/{id}/files (multipart)
  API->>FS: SHA-256 атымен сақтау
  API->>API: мерзімді қайта тексеру · updated_at
  T->>API: GET /materials/{id}/submissions
  API-->>T: барлық студенттің жұмыстары + файлдар
  T->>API: POST /gradebook/weekly {subject, group, kind, week}
  API-->>T: assessment + entries
  T->>API: PUT /assessments/{id}/grades {version, entries}
  API-->>T: сақталды (нұсқа артады, grade_audit)
  S->>API: GET /gradebook
  API-->>S: өз бағалары + ТК/Р есебі
```

### 5.3 Тіркелу және мақұлдау

```mermaid
sequenceDiagram
  autonumber
  actor N as Жаңа пайдаланушы
  actor A as Әкімші
  participant API as Сервер
  N->>API: POST /auth/register (approved = false)
  API-->>N: «Өтінім жіберілді»
  A->>API: GET /admin/users
  A->>API: POST /admin/users/{id}/approve
  N->>API: POST /auth/login ✔
```

## 6. Аутентификация және қауіпсіздік

- **Құпиясөз** — Argon2 (16 байт тұз, 32 байт хэш, 64 МБ жады, 3 итерация). Қате логинде де хэш салыстырылады (уақыт айырмашылығы болмауы үшін).
- **Токендер:** `access_token` (32 байт кездейсоқ, 15 минут) және `refresh_token` (48 байт, 30 күн). Базада — тек SHA-256 хэштері (`auth_sessions`).
- **Сессияны жарамсыз ету:** құпиясөз өзгерсе, `auth_version` артады — бұрынғы сессиялардың бәрі күшін жояды.
- **Тіркелу** `approved = false` күйінде жасалады; әкімші мақұлдамайынша кіру жоқ.
- **Құқықтар** әр сұрауда сервер жағында: студент тек өз жұмысы мен өз тобына ашық материалды көреді; оқытушы өз пәнінде жұмыс істейді; әкімші басқарады.
- **Клиент жағы:** Android-та сессия `SecureStore` арқылы AES/GCM-мен шифрланып сақталады; вебте сессия браузердің `localStorage`-інде.
- **HTTP тақырыптары** (`WebHeaders`): `Content-Security-Policy` (`style-src 'self'`), `X-Content-Type-Options: nosniff`, `Referrer-Policy`, API үшін `Cache-Control: no-store`.
- **Құпия деректер** (`private/`, `storage/`, `.env`, `*.db`) `.gitignore`-да, GitHub-қа түспейді.

## 7. Файлдар

Файлдар дискіде `storage/files/<sha256>` атымен сақталады (`UNISTUDY_STORAGE`), базада тек метадеректер (аты, өлшемі, MIME, кілті). Бір файл ≤ 200 МБ; тек рұқсат етілген кеңейтулер (`Blobs.TYPES`), MIME кеңейтуге сәйкес тексеріледі. Жүктеп алу рұқсатты тексеріп барып беріледі: студент өз жұмысының және өз тобына ашық материалдың файлдарын ғана алады. Жүктеу кезінде мерзім екі рет тексеріледі, сәтсіз жүктеу транзакциямен қайтарылады (жол да, файл да қалмайды).

## 8. Бағалау: баллдар қалай есептеледі

Есептеу серверде `GradeCalculation.java` ішінде жүреді; Android пен веб дайын нәтижені серверден алады, сондықтан екі клиентте баға бірдей. Параметрлер `server/src/main/resources/grade-policy.properties` файлында:

| Параметр | Мәні | Мағынасы |
|---|---|---|
| `period1.end` / `period2.end` | 7 / 15 | 1-кезең 1–7 апта, 2-кезең 8–15 апта |
| `completed.weeks` | 11 | аяқталған апта саны (кезең біткенше Р есептелмейді) |
| `weight.lecture` / `lab` / `sro` | 0.2 / 0.5 / 0.3 | ТК құрамындағы салмақ |
| `weight.tk` / `rk` | 0.5 / 0.5 | рейтингтегі ТК және РК салмағы |
| `weight.rating1` / `rating2` | 0.5 / 0.5 | рұқсат балындағы рейтингтер |
| `weight.admission` / `exam` | 0.6 / 0.4 | қорытындыдағы рұқсат пен емтихан |
| `threshold.admission` / `exam` | 50 / 50 | қорытынды үшін ең төменгі шек |

```mermaid
flowchart LR
  G["Сандық бағалар<br/>(НП, бос — есептелмейді)"] --> M["M(дәріс) · M(зертхана) · M(СРО)<br/>кезеңдегі орташа"]
  M --> TK["ТК = 0.2·дәріс + 0.5·зертхана + 0.3·СРО"]
  TK --> R["Р = 0.5·ТК + 0.5·РК<br/>(кезең аяқталғанда)"]
  RK(["РК — оқытушы енгізеді"]) --> R
  R --> ADM["Рұқсат = 0.5·Р1 + 0.5·Р2"]
  ADM --> F["Қорытынды = 0.6·Рұқсат + 0.4·Емтихан<br/>шарт: Рұқсат ≥ 50 және Емтихан ≥ 50"]
  EX(["Емтихан"]) --> F
```

1. **Апталық орташа** = Σ сандық бағалар / сандық бағалар саны. `НП` (NP) және бос мән орташаға кірмейді, `0` кіреді.
2. **Түр орташасы** (дәріс, зертхана, СРО): кезеңдегі барлық сандық баға бірдей салмақпен санақталады (апталық орташалардың орташасы емес).
3. **ТК** = 0.2·M(дәріс) + 0.5·M(зертхана) + 0.3·M(СРО). Үш түрдің бірінде баға болмаса, ТК бос қалады: жетіспейтін түр нөлге айналмайды, салмақ қайта бөлінбейді.
4. **Р (кезең рейтингі)** = 0.5·ТК + 0.5·РК. Р тек кезең аяқталғанда (`completed.weeks` ≥ 7 не 15) шығады.
5. **Рұқсат** = 0.5·Р1 + 0.5·Р2.
6. **Алдын ала қорытынды** = 0.6·Рұқсат + 0.4·Емтихан, тек екі шектен өткенде. Ресми `final` өрісі бос қалады.
7. Көрсетуде екі ондық таңбаға дейін дөңгелектенеді: `Math.round(x·100)/100`.

**Мысал.** Дәріс 90, зертхана 92, СРО 86, РК1 = 90 → ТК1 = 90·0.2 + 92·0.5 + 86·0.3 = **89.8**, Р1 = (89.8 + 90)/2 = **89.9**. Р2 = 80, Емтихан = 70 болса: Рұқсат = (89.9 + 80)/2 = **84.95**, Қорытынды = 84.95·0.6 + 70·0.4 = **78.97**. Жиын `0, 100, НП, бос` → орташа **50**.

> Бұл — алдын ала модель, университеттің ресми ережесі ретінде расталмаған. Тесттер (`GradeCalculationTest`) НП мен бос мәннің орташаға кірмеуін, жетіспейтін түрдің нөлге айналмауын және аяқталмаған кезеңнің ашық қалуын тексереді. Өзгерістер `grade_audit` кестесінде сақталады.

## 9. Клиенттер: Android және веб

| | Android (`android/`) | Веб (`server/src/main/resources/static/`) |
|---|---|---|
| Тіл | Java 17 + XML | таза JavaScript, CSS |
| Көрініс | `res/layout`, `res/drawable`, `res/values` | `app.js` (DOM), `app.css`, `parity.css` |
| HTTP | OkHttp 4.12 (`Api`) | `fetch('/api/...')` |
| Сессия | `SecureStore` (AES/GCM) | `localStorage` |
| Навигация | төменгі панель + ⋮ мәзірі | төменгі панель + ⋮ мәзірі |
| Карта | osmdroid (`MapActivity`) | Leaflet |

**Android қолданбасы:** `MainActivity` (кіру, басты бет, кабинет, навигация) · `AcademicScreens` (журнал, кесте) · `ContentScreens` (материалдар, тапсырмалар) · `Ui` (XML-ден карточка, түйме, өріс жасайтын көмекшілер) · `Api` (токенді жаңарту, қателер, сервер мекенжайы) · `SecureStore` · `Rules` (валидация) · `MapActivity`, `LocationAction` (карта, GPS) · `FileViewerActivity` (PDF/мәтін/сурет).

**Веб-клиент:** `route(name)` экранды жасайды → `api('/path')` `Authorization` тақырыбымен сұрау жібереді → жауап DOM-ға салынады; мерзімі біткенде `refresh` автоматты шақырылады.

### Дизайн сәйкестігі (`parity.css`)

Веб-интерфейстің түстері мен пішіндері Android ресурстарынан алынған:

| Элемент | Android | Веб |
|---|---|---|
| Негізгі түс | `indigo #243B6B` | `--ink / --teal: #243b6b` |
| Акцент | `accent #14B8A6` (навигациядағы 3dp сызық) | `.nav button.active::after` |
| Фон | `canvas #F5F7FC` | `--cream: #f5f7fc` |
| Карточка | `bg_card`: ақ, радиус 20dp | `.card`: радиус 20px |
| Hero | градиент `#20375C → #3C598F` | `.hero: linear-gradient` |
| Түймелер | `bg_primary` r12 / `bg_secondary` `#EFF3F9` r10 | `button` / `button.secondary` |
| Өріс | `bg_field`: `#FAFAFE`, жиек `#DADCE9`, r14 | `input, select, textarea` |

Бір экран, екі клиент — Android (сол жақта) және веб (оң жақта):

<p align="center">
<img src="assets/screens/android_login.png" width="300" alt="Android: кіру">&nbsp;&nbsp;&nbsp;&nbsp;
<img src="assets/screens/login.png" width="300" alt="Веб: кіру">
</p>

## 10. Қолданбаны экран бойынша шолу

Әр экран өз түсініктемесімен берілген. Экрандар веб-нұсқадан (390 px, демо-деректер) алынған; Android-та сол функциялар сол API арқылы жұмыс істейді.

### 10.1 Кіру және тіркелу

#### Кіру

<p align="center"><img src="assets/screens/login.png" width="300" alt="Кіру"></p>

- Логин мен құпиясөз `POST /api/auth/login` арқылы тексеріледі; көз белгісі құпиясөзді көрсетеді.
- «Тіркелу» және «Құпиясөзді қалпына келтіру» түймелері сол экраннан ашылады.
- Құпиясөзді қалпына келтіру үшін әкімші берген код қажет.

#### Тіркелу

<p align="center"><img src="assets/screens/register.png" width="300" alt="Тіркелу"></p>

- Аты-жөні, логин, құпиясөз (кемінде 8 таңба, қайталау), рөл (студент/оқытушы) және топ.
- Өтінім `approved = false` күйінде сақталады — әкімші мақұлдамайынша кіру мүмкін емес.

### 10.2 Студент

<p align="center"><img src="assets/flows/student.gif" width="330" alt="Студент сценарийі (анимация)"></p>

<p align="center"><sub>Студенттің жолы: басты бет → материалдар → тапсырмалар → жауап → бағалар → күнтізбе → кабинет</sub></p>

#### Басты бет

<p align="center"><img src="assets/screens/student_home.png" width="300" alt="Басты бет"></p>

- Студенттің аты мен тобы, «Сабақ кестесі» түймесі.
- «Материалдар», «Тапсырмалар» және «Менің бағаларым» жылдам өтулері.
- Төменде өзіне қолжетімді пәндер карточкалары: код, атауы, оқытушысы, «Материалдарға өту».

#### Материалдар

<p align="center"><img src="assets/screens/student_materials.png" width="300" alt="Материалдар"></p>

- Іздеу, пән, апта және түр бойынша сүзгі.
- Тек жарияланған және студенттің тобына ашық материалдар көрінеді.
- «Ашу» — толық карточка, «Жүктеу» — файлдарды алу.

#### Тапсырмалар

<p align="center"><img src="assets/screens/student_tasks.png" width="300" alt="Тапсырмалар"></p>

- Зертханалық жұмыстар мен СРО.
- Әр карточкада орындалу күйі: ✓ Тапсырылды, ★ Бағаланды, ◷ Мерзімі өтті.
- Тапсыру мерзімі көрсетіледі.

#### Жауап жіберу

<p align="center"><img src="assets/screens/student_task-detail.png" width="300" alt="Жауап жіберу"></p>

- Мәтін және бірнеше файл (әрқайсысы ≤ 200 МБ).
- Мерзімді сервер сағатымен тексереді (`SubmissionDeadline`), сондықтан телефон уақытын өзгерту шектеуді айналып өтпейді.
- Мерзім өткен соң жауап тек оқуға ашық.

#### Күнтізбе

<p align="center"><img src="assets/screens/student_schedule.png" width="300" alt="Күнтізбе"></p>

- Айлық көрініс; сабағы бар күндер белгіленеді.
- Таңдалған күннің сабақтары: уақыты, пән, түрі, аудитория, оқытушы.
- «Бүгін» және ай ауыстыру түймелері.

#### Менің бағаларым

<p align="center"><img src="assets/screens/student_grades.png" width="300" alt="Менің бағаларым"></p>

- Пән бойынша 1–15 апта кестесі (дәріс, СРО, зертхана); ұяшықты басса — сол аптадағы жұмыстар.
- Астында ТК1, РК1, Р1, ТК2, РК2, Р2, Емтихан, Қорытынды.
- «—» — баға әлі қойылмаған, НП — қатыспады. Формула: [8-бөлім](#8-бағалау-баллдар-қалай-есептеледі).

#### Менің пәндерім

<p align="center"><img src="assets/screens/student_subjects.png" width="300" alt="Менің пәндерім"></p>

- Пән карточкалары: коды, атауы, оқытушысы.
- Материалдар мен тапсырмаларға өту, пәнге байланысты сыртқы сілтемелер.

#### Жеке кабинет

<p align="center"><img src="assets/screens/student_profile.png" width="300" alt="Жеке кабинет"></p>

- Рөл, аты-жөні, логин және топ.
- Логин мен профильді өзгерту; құпиясөзді ауыстыру (барлық ескі сессия жарамсыз болады).
- Оқу бөлімдеріне жылдам өту; байланыс және мекенжай картасы.

### 10.3 Оқытушы

<p align="center"><img src="assets/flows/teacher.gif" width="330" alt="Оқытушы сценарийі (анимация)"></p>

<p align="center"><sub>Оқытушының жолы: тапсырмалар → студент жұмыстары → бағалар журналы → топтар</sub></p>

#### Басты бет

<p align="center"><img src="assets/screens/teacher_home.png" width="300" alt="Басты бет"></p>

- Жылдам өтулер: материалдар, тапсырмалар, «Бағалар журналы», «Топтар мен студенттер».
- Оқытушының өз пәндері.

#### Тапсырмалар тізімі

<p align="center"><img src="assets/screens/teacher_tasks.png" width="300" alt="Тапсырмалар тізімі"></p>

- «+ Тапсырма қосу» және сүзгілер.
- Әр тапсырмада **«Жауаптарды қарау · N»** түймесі: N — жіберілген жұмыс саны (`GET /api/materials/{id}/submissions`).
- ⋮ мәзірінде өңдеу және жою.

#### Студент жұмыстары

<p align="center"><img src="assets/screens/teacher_answers.png" width="300" alt="Студент жұмыстары"></p>

- «Жіберілген жұмыстар» бөлімі сипаттамадан кейін бірден тұрады.
- Студент аты, жаңарту уақыты, жауап мәтіні және файлдары (алдын ала қарау, жүктеп алу).
- Оқытушыға сервер барлық жұмысты қайтарады, студентке — тек өзінікін.

#### Материал қосу

<p align="center"><img src="assets/screens/teacher_editor.png" width="300" alt="Материал қосу"></p>

- Пән, атау, бөлім (материал/тапсырма), түр, апта, сипаттама, қолжетімді топтар, файлдар (200 МБ дейін).
- «Студенттерге жариялау» алынса — материал жоба күйінде қалады және студентке көрінбейді.

#### Бағалар журналы

<p align="center"><img src="assets/screens/teacher_grades.png" width="300" alt="Бағалар журналы"></p>

- Пән мен топ таңдалады, дәріс/СРО/зертхана ауыстырылады.
- Кесте — таңдалған топтың барлық студенті мен 1–15 апта; апта таңдалса, баға қою немесе өзгерту ашылады.
- Бағалау атауы серверде автоматты жасалады; тек өзгерген ұяшықтар сақталады (нұсқа тексерумен).

#### Топтар мен студенттер

<p align="center"><img src="assets/screens/teacher_groups.png" width="300" alt="Топтар мен студенттер"></p>

- Жаңа топ құру, топты пәнге байланыстыру.
- Топтағы студенттер тізімі және студентке дайын аккаунт ашу.

### 10.4 Әкімші

<p align="center"><img src="assets/flows/admin.gif" width="330" alt="Әкімші сценарийі (анимация)"></p>

<p align="center"><sub>Әкімшінің жолы: басқару → аккаунттар мен өтінімдер → пән → сабақ жоспарлау → кесте</sub></p>

#### Басты бет

<p align="center"><img src="assets/screens/admin_home.png" width="300" alt="Басты бет"></p>

- «Оқу кеңістігін басқару» блогы: оқытушылар мен студенттер, топтар, пәндер мен оқытушылар, кестені басқару.

#### Аккаунттарды басқару

<p align="center"><img src="assets/screens/admin_accounts.png" width="300" alt="Аккаунттарды басқару"></p>

- Оқытушы/студент/әкімші саны, іздеу және рөл мен топ бойынша сүзгі.
- «Мақұлдауды күтеді» белгісі бар өтінімдерді әкімші мақұлдайды (`POST /api/admin/users/{id}/approve`).

#### Пайдаланушы өңдеу

<p align="center"><img src="assets/screens/admin_user.png" width="300" alt="Пайдаланушы өңдеу"></p>

- Аты, логин, рөл, топ, белсенділік.
- Құпиясөзді қалпына келтіру коды әкімші арқылы беріледі.

#### Пән

<p align="center"><img src="assets/screens/admin_subject.png" width="300" alt="Пән"></p>

- Толық атауы, коды, көрсетілетін оқытушы, сипаттама.
- Пәнді жүргізетін оқытушылар мен оқитын топтарды таңдау; студентке материал өз тобы арқылы ашылады.

#### Сабақ жоспарлау

<p align="center"><img src="assets/screens/admin_lesson.png" width="300" alt="Сабақ жоспарлау"></p>

- Пән, түр, оқытушы, қатысатын топтар, күн, уақыт және аудитория.
- Сервер бір уақыттағы оқытушы, топ немесе аудитория қақтығысын тексереді (`conflict()`).
- Бірнеше топқа ортақ дәріс бір оқиға болып біріктіріледі.

#### Кесте

<p align="center"><img src="assets/screens/admin_schedule.png" width="300" alt="Кесте"></p>

- Әкімші күнтізбеден күнді таңдап, сабақты қосады не өңдейді.

## 11. Орналастыру және пайдалану

```mermaid
flowchart LR
  P["Телефон / ноутбук"] -- "HTTPS" --> TS["Tailscale Funnel<br/>desktop-pi67gp5.tailc1ea73.ts.net"]
  TS -- "proxy" --> J["java -jar UniStudy-server.jar<br/>127.0.0.1:8000"]
  J --> D[("private/unistudy.db")]
  J --> F[("storage/files")]
```

| Әрекет | Команда |
|---|---|
| Серверді қосу және интернетке шығару | `.\start-public.ps1` (серверді іске қосып, `tailscale funnel --bg 8000` орындайды) |
| Тек жергілікті сервер | `.\run-server.ps1` (`UNISTUDY_DB`, `UNISTUDY_STORAGE`, `SERVER_PORT` айнымалылары) |
| Серверді жинау | `.\build-server.ps1` (тесттермен `bootJar`) |
| APK жинау | `.\build-apk.ps1` (`:app:assembleDebug`) |
| Жағдайды тексеру | `GET /api/health` → `{"status":"ok"}` |

Бұлтқа орналастыру үшін `Dockerfile` және `render.yaml` дайын (Render, тұрақты диск қажет — ақылы жоспар).

## 12. Тестілеу

- **Сервер (JUnit):** `./gradlew test` — баға есебі (`GradeCalculationTest`), апталық журнал, кесте, тапсыру мерзімі, миграциялар және API тесттері.
- **Android:** JVM-тесттер (`Rules`, валидация) және Espresso аспаптық тесттер (`androidTest`).
- Серверді жинағанда тесттер автоматты түрде орындалады (`build-server.ps1`).

## 13. Шектеулер мен даму бағыты

| Шектеу | Салдары / келесі қадам |
|---|---|
| Сервер бір компьютерде жұмыс істейді | Компьютер өшсе, қолжетімсіз. Тұрақты хостингке (`Dockerfile`/`render.yaml` дайын) көшу мүмкін. |
| SQLite — бір жазу процесі | Шағын топ үшін жеткілікті; үлкен жүктемеде PostgreSQL-ға көшу (`docker-compose.yml` үлгісі бар). |
| Баға моделі — алдын ала | Ресми ереже расталғанда `grade-policy.properties` ішіндегі салмақ пен шектер өзгертіледі. |
| Веб-клиент фреймворксіз | Қарапайым және тәуелсіз; экран саны өсіп кетсе, компоненттерге бөлу керек. |
| Файл сканері жоқ | Тек кеңейту мен MIME тексеріледі; антивирус тексерісі қосуға болады. |

## 14. Репозиторий құрылымы

```text
UniStudy-Java-XML/
├── android/                         # Android қолданбасы (Java + XML)
│   └── app/src/main/
│       ├── java/kz/unistudy/app/    # MainActivity, Api, Ui, ContentScreens, AcademicScreens, ...
│       └── res/                     # layout, drawable, values, xml
├── server/                          # Java сервері (Spring Boot)
│   └── src/main/
│       ├── java/kz/unistudy/        # Auth, Academy, FilesApi, Gradebook, Schedule, ...
│       └── resources/
│           ├── schema.sql           # дерекқор схемасы
│           ├── grade-policy.properties
│           └── static/              # веб-клиент (index.html, app.js, app.css, parity.css)
├── docs/                            # құжаттама және скриншоттар
├── start-public.ps1                 # сервер + Tailscale Funnel
├── run-server.ps1 · build-server.ps1 · build-apk.ps1
├── Dockerfile · render.yaml         # бұлтқа орналастыру үлгісі
└── README.md
```
