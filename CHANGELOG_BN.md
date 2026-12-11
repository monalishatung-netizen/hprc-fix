# Ekhon porjonto shob poriborton (HPRC tool theke security porjonto)

## A. HPRC Tool (notun kore lekha)
- Menu te 3 ta option: **HPRC Scan** (Scan + Fill), **Individual Scan**, **HPRC Register Scan**
- Excel (class sheet) app e save thake; notun Excel, delete, export `.xlsx` (Formative/Summative/LPCD/BCO/DPLS sheet)
- Student portal theke Fetch kora; student name e tap kore scan
- **Auto scanner:** category/term/subject select korte hoy na; page er heading dekhe nijei bujhe; ek student er onek page; review kore save; khali marks = 0
- Camera te tap kore focus, LIGHT button
- **Online AI reading (optional):** Gemini free key (user nijer) ba Claude key; chobi cropped, druto; Faster / More accurate model chip
- **Fill:** portal page theke class/section/category/subject/term dhore; na pele ADJUST; class/section mile na hole shotorko; "nothing to fill" er karon likhe dey
- Individual Scan ar Register Scan o auto scanner use kore

## B. Security (v23–v25)
- Admin ID/password app theke soriye server e (hash, Script Properties); admin login ekhon server verify kore
- Admin 6 bar, user 8 bar bhul password dile 15 minute lock
- Release e code obfuscation + shrink; WebView remote debugging shudhu debug build e
- 4 stor: Server / Official app signature / Root-Hook-Debugger detect / Network (system CA only); `SecurityLog` sheet; `SECURITY_MODE` monitor → enforce → strict
- Release APK signing key GitHub Secrets e
- **Ek phone = ek account** (`DEVICE_IN_USE`)
- **Ek Banglar Shiksha ID = ek user** (`portal_bound_id`, mismatch hole sign out)
- **Release e screenshot / screen recording bondho** (debug e noy)

## C. Ager moto-i ache (bodlai ni)
User active/inactive, expiry (30 din), device lock, session token, tool permission, admin panel, hub, portal state report

## D. v26 (ei update)
- Tool khola thakle admin tool bondho korle ekhon **40 second er moddhe** nijei bondho hoye jay (ager moto shudhu tool abar kholle bondho hoto)

## E. v27
- App protibar nijer **version code** server ke pathay; server **minimum_version_code** (Admin panel) er kom hole login/session refuse kore (purono app ke message + sign out)
- Config e download link na thakleo purono app ke bondho rakhe (Update required dialog)
- **Banglar Shiksha link** bodlale cholte thaka app (v27+) ~40 second e nije portal reload kore
- `VERSION_CONTROL_BN.md` e step-by-step

## F. v28 – BCO tool update (baki kichu bodlai ni)
- Student sonkhya auto: 100 er limit nei, jotojon student toto jon fill hoy (khali rakhle shob)
- Proti student er box sonkhya auto (11, 15 ba je page e jotota); ager "exactly 11" shorto nei
- Grade niyom nijer moto: kotojon student por por niyom bodlabe (5, 10 ...), A/B/C/D konta use hobe, proti group e koyta, proti group e koto barbe/komba
- Exact student range diye alada alada count (1-5: B=2, C=1 ...)
- Ager niyom (Classic A+B) preset hishebe thake ar agerti-r moto-i kaj kore
- Manual A/B/C/D dropdown mode ager moto
