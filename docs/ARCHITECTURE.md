# UniStudy — архитектура және жұмыс принципі

UniStudy — Kazakh тіліндегі оқу платформасы: студент, оқытушы және әкімші үшін бір **Java сервері**, оған қосылатын **Android қолданбасы** (Java + XML) және сол сервердің ішіне орнатылған **веб-нұсқа**. Үшеуі де бір ғана базаны қолданады: браузерде немесе APK-да жасалған аккаунт, жүктелген файл, қойылған баға — бәрі бір серверде сақталады.

> Скриншоттар — жасанды демо-деректермен (`demo-admin`, `demo-teacher`, `demo-student`). Нақты студенттердің деректері репозиторийде жоқ.

## 1. Жалпы сызба

```mermaid
flowchart LR
  subgraph Clients[Клиенттер]
    A[Android APK<br/>Java + XML, OkHttp]
    W[Веб: браузер<br/>HTML/CSS/JS, iPhone / ноутбук]
  end
  A -- HTTPS + JSON /api --> F
  W -- HTTPS + JSON /api --> F
  F[Tailscale Funnel<br/>https://desktop-pi67gp5.tailc1ea73.ts.net] --> S
  subgraph PC[Компьютер / сервер]
    S[Spring Boot 3.5<br/>REST API + статикалық веб]
    DB[(SQLite<br/>unistudy.db)]
    FS[(storage/files<br/>SHA-256 атаулы файлдар)]
    S --> DB
    S --> FS
  end
```

Бір сервер процесі екі жұмыс істейді:

1. `/api/**` — REST API (JSON).
2. `/` және `/app.js`, `/app.css`, `/parity.css` — веб-клиент (статикалық файлдар, jar ішінде `BOOT-INF/classes/static`).

Сондықтан веб пен APK **бір мекенжайға** (`https://…ts.net`) қосылады, CORS қажет емес, ал веб `fetch('/api/...')` қатысты жолмен жұмыс істейді.

## 2. Технологиялар

| Қабат | Технология |
|---|---|
| Сервер | Java 17+/21, Spring Boot 3.5.8 (`spring-boot-starter-web`, `-jdbc`), Gradle |
| База | SQLite (`org.xerial:sqlite-jdbc`), HikariCP, схема `schema.sql` + миграциялар |
| Құпиясөз | Argon2 (`spring-security-crypto`) |
| Android | Java, XML layout/drawable, `OkHttp 4.12`, `osmdroid` (карта), `androidx.core` |
| Веб | таза JavaScript (фреймворксіз), CSS, Leaflet (карта) |
| Желіге шығару | Tailscale Funnel (тегін, тұрақты HTTPS-мекенжай) |

## 3. Сервер (`server/`)

`server/src/main/java/kz/unistudy/`:

| Файл | Міндеті |
|---|---|
| `Application.java` | Spring Boot бастапқы нүктесі |
| `Auth.java` | кіру, тіркелу, токендер, құпиясөз, әкімші пайдаланушы басқаруы |
| `Academy.java` | топтар, пәндер, материалдар/тапсырмалар (CRUD) |
| `FilesApi.java` + `Blobs.java` | материал мен студент жұмысының файлдары: жүктеу, жүктеп алу, жою |
| `Gradebook.java`, `GradeCalculation.java`, `GradeMerge57.java` | апталық журнал, бағалау, қорытынды есептеу |
| `Schedule.java` | сабақ кестесі (күн, топ, аудитория, оқытушы) |
| `SubmissionDeadline.java` | тапсыру мерзімін серверлік уақытпен тексеру (`Asia/Qyzylorda`) |
| `Store.java` | SQL көмекшілері, ағымдағы пайдаланушы, құқықтарды тексеру |
| `WebHeaders.java` | қауіпсіздік тақырыптары: CSP, `nosniff`, `Referrer-Policy`, API үшін `no-store` |
| `Input.java`, `ApiError.java` | кіріс деректерін валидациялау, қате форматы |

### 3.1 Деректер базасы

Негізгі кестелер: `users`, `groups`, `subjects`, `materials`, `attachments`, `submissions`, `submission_files`, `schedule`, `assessments`, `grade_entries`, `grade_components`, `grade_audit`, `auth_sessions`, `schema_migrations`.

- Пәннің оқытушылары мен топтары, материалдың топтары — `group_ids`/`teacher_ids` тізімдері.
- Студенттің жұмысы: бір материалға бір студентке бір `submissions` жолы (`UNIQUE(material_id, student_id)`), оның файлдары — `submission_files`.
- Барлық өзгерістер транзакциямен жүреді; файл жүктеу сәтсіз болса, қосылған жол мен файл бірге қайтарылады.

### 3.2 Рөлдер мен құқықтар

| Рөл | Не істей алады |
|---|---|
| **Студент** | өз пәндерін, материалдарын, тапсырмаларын көреді; жауап мәтінін және файлдарды жібереді (мерзімге дейін); өз бағаларын көреді |
| **Оқытушы** | өз пәндерінің материалдары мен тапсырмаларын қосады/өзгертеді; студенттердің жұмыстарын көреді; журналға баға қояды |
| **Әкімші** | аккаунттарды (құру, мақұлдау, құпиясөзді қалпына келтіру), топтарды, пәндерді, сабақ кестесін басқарады |

Құқықтар сервер жағында тексеріледі (`Store.user()/staff()/admin()`); клиенттегі жасырылған түймелер қауіпсіздікке жатпайды.

### 3.3 Аутентификация

1. `POST /api/auth/login` → `access_token` (32 байт кездейсоқ, 15 минут) және `refresh_token` (48 байт, 30 күн).
2. Базада токендердің **хэштері** (`auth_sessions`) сақталады, шикі токен емес.
3. `Authorization: Bearer <access_token>` — әр сұрауда. Мерзімі біткенде клиент `POST /api/auth/refresh` шақырады.
4. Құпиясөзді өзгерткенде `auth_version` артады — барлық ескі сессия жарамсыз болады.
5. Құпиясөз Argon2-мен хэштеледі; логин қатесінде уақыт айырмашылығы болмауы үшін жалған хэш салыстырылады.
6. Тіркелу (`POST /api/auth/register`) аккаунтты `approved=false` күйінде жасайды; әкімші `POST /api/admin/users/{id}/approve` жасамайынша кіру мүмкін емес.

### 3.4 Файлдар

Файлдар дискіде `storage/files/<sha256>` атымен сақталады (`UNISTUDY_STORAGE`), базада тек метадеректер (аты, өлшемі, MIME, кілті). Бір файлға 200 МБ дейін, тек рұқсат етілген кеңейтулер (`Blobs.TYPES`). Жүктеп алу `Authorization` тексерумен жүреді: студент тек өз жұмысының және өз тобына ашық материалдың файлдарын алады.

### 3.5 Бағалау

Саясат `grade-policy.properties` ішінде: дәріс 0.2, зертхана 0.5, СРО 0.3; ТК/РК, рейтинг 1/2 (0.5/0.5), рұқсат 0.6 + емтихан 0.4. Оқытушы журналда апта + түр (дәріс/зертхана/СРО) бойынша баға қояды (`POST /api/gradebook/weekly` → `PUT /api/assessments/{id}/grades`), сервер орташаны және қорытындыны есептейді. `НП` (қатыспады) орташаға кірмейді; өзгерістер `grade_audit`-те сақталады.

## 4. API қысқаша

| Топ | Жолдар |
|---|---|
| Қызмет | `GET /api/health` |
| Auth | `POST /api/auth/login`, `/refresh`, `/logout`, `/register`, `/password`, `/reset`; `GET /api/auth/me`; `PATCH /api/auth/profile` |
| Әкімші | `GET/POST /api/admin/users`, `PATCH /api/admin/users/{id}`, `POST …/approve`, `POST …/reset` |
| Топ/пән | `GET/POST /api/groups`, `GET/POST /api/groups/{id}/students`, `POST /api/groups/{id}/new-student`, `GET/POST /api/subjects`, `PATCH /api/subjects/{id}` |
| Материал | `GET/POST /api/materials`, `GET/PATCH/DELETE /api/materials/{id}`, `POST /api/materials/{id}/files`, `GET/DELETE /api/files/{id}` |
| Жұмыстар | `GET /api/materials/{id}/submissions`, `PUT /api/materials/{id}/submission`, `POST /api/submissions/{id}/files`, `GET/DELETE /api/submission-files/{id}` |
| Журнал | `GET /api/gradebook`, `POST /api/gradebook/weekly`, `POST /api/assessments`, `PUT /api/assessments/{id}/grades`, `PUT /api/gradebook/components` |
| Кесте | `GET/POST /api/schedule`, `PATCH/DELETE /api/schedule/{id}` |

## 5. Android қолданбасы (`android/`)

Java + XML. Көрініс — `res/layout`, `res/drawable`, `res/values` (түстер, стильдер); логика — `app/src/main/java/kz/unistudy/app/`:

| Класс | Міндеті |
|---|---|
| `MainActivity` | бір Activity: кіру, басты бет, кабинет, төменгі навигация, мәзір |
| `AcademicScreens`, `ContentScreens` | журнал/кесте және материал/тапсырма экрандары |
| `Ui` | XML-ден көріністі жасайтын шағын көмекшілер (карточка, түйме, өріс, бейдж) |
| `Api` | OkHttp клиент, токенді жаңарту, қате хабарламалары, сервер мекенжайы |
| `SecureStore` | сессияны шифрланған түрде сақтау |
| `Rules` | валидация (мысалы, сервер URL тексеру) |
| `MapActivity`, `LocationAction` | карта (osmdroid) және рұқсатпен GPS |
| `FileViewerActivity` | жүктелген файлды қарау |

Әдепкі сервер мекенжайы — `https://desktop-pi67gp5.tailc1ea73.ts.net` (`Api.defaultEndpoint()`); эмуляторда `http://10.0.2.2:8000`. Мекенжайды кіру экранындағы «Сервер баптауы» арқылы ауыстыруға болады.

## 6. Веб-клиент (`server/src/main/resources/static/`)

| Файл | Міндеті |
|---|---|
| `index.html` | бос қабық (`#app`), CSS/JS қосу |
| `app.js` | бүкіл клиент: `auth()`, `shell()`, `route()` және экрандар (`home`, `materials`, `detail`, `schedule`, `gradesPage`, `profile`, `adminPage`, …) |
| `app.css` | негізгі стильдер |
| `parity.css` | **Android дизайнымен сәйкестендіру қабаты**: түстер (`#243B6B`, `#14B8A6`), карточка/түйме/өріс радиустары, төменгі навигация, hero, кесте |
| `vendor/leaflet` | карта |

Жұмыс принципі: `route(name)` экранды жасайды → `api('/path')` `fetch('/api/...')` + `Authorization` тақырыбымен сұрау жібереді → жауап DOM-ға салынады. Сессия браузерде сақталады, мерзімі біткенде `refresh` автоматты шақырылады. Веб-клиент серверден бөлек құпия сақтамайды.

## 7. Бір сервер, үш клиент: деректер ағыны

Мысал — студент жұмыс жібереді, оқытушы көреді:

1. Студент (iPhone браузері **немесе** APK) `PUT /api/materials/{id}/submission` → мәтін `submissions` кестесіне түседі.
2. Файлдар `POST /api/submissions/{id}/files` → `storage/files/<sha256>` + `submission_files` жолы.
3. Оқытушы (ноутбук **немесе** APK) `GET /api/materials/{id}/submissions` → сол жұмыстарды көреді. Тапсырмалар тізімінде «Жауаптарды қарау · N» түймесі бар.
4. Оқытушы журналға баға қояды → студент «Менің бағаларым» бөлімінде көреді.

Аккаунт та солай: кез келген клиентте жасалған тіркелу өтінімі бір `users` кестесіне түседі, әкімші мақұлдағаннан кейін екі клиентте де кіруге болады.

## 8. Іске қосу және орналастыру

- Серверді іске қосу: `run-server.ps1` (немесе `run-server.cmd`), порт 8000, `UNISTUDY_DB` және `UNISTUDY_STORAGE` айнымалылары.
- Интернетке шығару: `start-public.ps1` серверді қосып, `tailscale funnel --bg 8000` орындайды. Мекенжай тұрақты, тегін, сертификатты Tailscale береді.
- Сервер компьютерде жұмыс істейді → компьютер қосулы және онлайн болуы керек. Мұны өзгерту үшін `Dockerfile` + `render.yaml` (Render) дайын, бірақ тұрақты дискі үшін ақылы жоспар қажет.
- Жинау: `build-server.ps1` (jar), `build-apk.ps1` (debug APK).

## 9. Қауіпсіздік

- Құпиясөз — Argon2; токендер — тек хэшімен; әр сұрауда рөл және иелік тексеріледі.
- `Content-Security-Policy: style-src 'self'` және `nosniff`; API жауаптары `Cache-Control: no-store`.
- Файл өлшемі (200 МБ) мен түрі шектелген: тек рұқсат етілген кеңейтулер тізімі, MIME кеңейтуге сәйкес тексеріледі; деректерді валидациялау `Input.java` ішінде.
- Нақты база (`private/`), файлдар (`storage/`), `.env` — `.gitignore`-да, GitHub-қа түспейді.
- Тіркелу әкімші мақұлдауынсыз жұмыс істемейді.

## 10. Экрандар (веб, 390 px, демо-деректер)

Android-пен салыстыру үшін кіру экраны (Android):

<p><img src="screenshots/android-login.png" width="240" alt="Android: кіру"></p>

### Кіру және тіркелу
<p>
<img src="screenshots/web/login.png" width="240" alt="Кіру">
<img src="screenshots/web/register.png" width="240" alt="Тіркелу">
</p>

### Студент
<p>
<img src="screenshots/web/student-home.png" width="240" alt="Басты бет">
<img src="screenshots/web/student-materials.png" width="240" alt="Материалдар">
<img src="screenshots/web/student-tasks.png" width="240" alt="Тапсырмалар">
</p>
<p>
<img src="screenshots/web/student-task-detail.png" width="240" alt="Тапсырма: жауап жіберу">
<img src="screenshots/web/student-schedule.png" width="240" alt="Күнтізбе">
<img src="screenshots/web/student-grades.png" width="240" alt="Менің бағаларым">
</p>
<p>
<img src="screenshots/web/student-subjects.png" width="240" alt="Пәндерім">
<img src="screenshots/web/student-profile.png" width="240" alt="Кабинет">
</p>

### Оқытушы
<p>
<img src="screenshots/web/teacher-home.png" width="240" alt="Басты бет">
<img src="screenshots/web/teacher-tasks.png" width="240" alt="Тапсырмалар және жауаптар саны">
<img src="screenshots/web/teacher-task-detail.png" width="240" alt="Студент жұмыстары">
</p>
<p>
<img src="screenshots/web/teacher-editor.png" width="240" alt="Материал қосу">
<img src="screenshots/web/teacher-grades.png" width="240" alt="Бағалар журналы">
<img src="screenshots/web/teacher-groups.png" width="240" alt="Топтар">
</p>

### Әкімші
<p>
<img src="screenshots/web/admin-home.png" width="240" alt="Басты бет">
<img src="screenshots/web/admin-admin.png" width="240" alt="Аккаунттарды басқару">
<img src="screenshots/web/admin-user-editor.png" width="240" alt="Пайдаланушы">
</p>
<p>
<img src="screenshots/web/admin-subject-editor.png" width="240" alt="Пән">
<img src="screenshots/web/admin-lesson-editor.png" width="240" alt="Сабақ жоспарлау">
<img src="screenshots/web/admin-schedule.png" width="240" alt="Кесте">
</p>
