# Security update (v23) – kon kon step korte hobe

## Ki bodlano hoyeche
1. **Admin ID/password ar app e nei** (ager APK te lekha chilo – keu khule dekhte pelo). Ekhon server (Google Apps Script) check kore.
2. **Admin login ekhon server e verify hoy.** Ager app nijer bhitor compare korto.
3. **Admin password server e hash kore Script Properties e rakha hoy**, `Code.gs` file e noy (GitHub e gele keu dekhte parbe na).
4. **Brute-force lock:** admin e 6 bar bhul hole 15 minute lock. Normal user e ek account e 8 bar bhul password hole 15 minute lock.
5. **Release APK e code obfuscation + shrink on** (`isMinifyEnabled = true`).
6. **WebView remote debugging ekhon shudhu debug build e** (release e bondho).
7. Admin app restart korle **abar password dite hobe** (password phone e save hoy na).

## Tomar ekhon ja korte hobe (ei krome)

### Dhap 1 – Apps Script update koro
1. Google Apps Script e tomar project khulo, `Code.gs` er shob kichu ei zip er `google-apps-script/Code.gs` diye **replace** koro.
2. `setupAdminOnce` function e `NEW_ID` ar `NEW_PASSWORD` e tomar **notun** admin id ar **lomba password** (kom kore 10 char, ekta lomba bakyo bhalo) lekho.
3. Upore function dropdown theke `setupAdminOnce` select kore **Run** chapo. Permission chaile Allow koro. "Execution completed" dekhale hoye geche.
4. **Ebar function er bhitor NEW_ID ar NEW_PASSWORD abar placeholder ("PUT_ADMIN_ID_HERE" ...) kore rakho** ar save koro. Asol password file e rekho na.
5. **Deploy > Manage deployments > Edit > New version > Deploy.** (Web app URL ager-i thakbe.)

### Dhap 2 – Notun app build koro
GitHub e ei zip push korle Actions notun APK banabe. Admin phone e notun APK install koro. Notun app e admin ID ar **notun password** diye login koro.

### Dhap 3 – Ager password ke "leak" dhore nao
Ager admin ID/password (`9679843774` / `9933115114`) ager APK ar chat e chhilo, tai **ager password ar kokhono use korbe na.** Dhap 1 e tumi notun password dile ager ta sathe sathe bekar.
Ar Google Sheet e `Users` ar `ToolPermissions` ekbar dekhe nao kono odbhut change hoyeche kina (hठaat expiry barano, notun user, ityadi).

## Ei update jeta pare na
- Keu jodi tomar APK khule **nije alada app baniye** nay, tar app e "tool bondho" er app-er-bhitorer check nei. Kintu se **server theke admin kaj, login, token kichu pabe na**, ar admin password er upor brute-force kaj korbe na (lock).
- Banglar Shiksha portal tomar niyontrone nei; keu browser e manually portal e kaj korte pare.
- Apps Script er URL gopon rakha jay na (app e thakte hoy). Tai tar upor rate-limit/lock thaka joruri; ta ekhon login e ache.
- Admin er kichu API call GET fallback e URL e password pathate pare (purono compatibility). Eta pore bondho korbo, ekhon kaj ache.

## Release APK test koro
`isMinifyEnabled = true` thakle code chhoto o obfuscate hoy. Ami eta phone e chalate pari ni, tai **release APK ekbar chalie** login, portal, HPRC scan, Excel tool shob dekhe nio. Kono jinish bhenge gele `app/build.gradle.kts` e `isMinifyEnabled = false` kore build koro ar amake bolo.

---
# v24 – 4 ta stor (payment app er moto)

| Stor | Ki kore | Kothay |
|---|---|---|
| **1. Server (shobcheye shokto)** | Login, admin, session, expiry, device lock, brute-force lock shob server e check hoy | `Code.gs` |
| **2. App asol kina (signature)** | App tar signing certificate er SHA-256 server ke pathay. Server shudhu tomar official app ke chole | `SecurityGuard.kt` + `ALLOWED_SIG_SHA256` |
| **3. Phone/hacking tool check** | Root, emulator, debugger, Frida/Xposed hook dhore server ke jonay. Server chaile block kore | `SecurityGuard.kt` + `SECURITY_MODE` |
| **4. Network** | Shudhu phone er built-in certificate trust kore; user-installed proxy certificate diye traffic dekha/bodlano jay na | `network_security_config.xml` |

Sathe: **admin password server e (hash)**, **code obfuscation**, **WebView debugging release e bondho**, **SecurityLog sheet** (shob odbhut ghotona likha thake).

## Prothome KICHU BLOCK HOY NA (monitor mode)
Default `SECURITY_MODE = monitor`: server shudhu **Google Sheet e `SecurityLog` naam e notun sheet e likhe rakhe**, kauke block kore na. Tai ei update diye keu bhul kore lockout hobe na.

## Tighten korar dhap (dhire dhire)
1. Notun APK user der dao. Kichu din `SecurityLog` dekho: `SIG_SEEN` (tomar app er signature), `ROOT_OR_EMULATOR`, `HOOK_OR_DEBUGGER`, `SIG_MISMATCH`.
2. **Tomar app er signature thik rakhte hole nijer signing key lagbe.** GitHub Actions er debug APK er signature **protibar bodlay**, tai oita diye "official app" chena jay na. Key baniye GitHub Secrets e rakho:
   ```
   keytool -genkeypair -v -keystore release.jks -alias bspsms -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 release.jks     # ei output ta KEYSTORE_BASE64 secret e dao
   ```
   GitHub repo > Settings > Secrets and variables > Actions e 4 ta secret: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (= bspsms), `KEY_PASSWORD`.
   **release.jks file ar password kothao haraio na ar GitHub e commit koro na.** Hariye gele sob user ke notun key er app install korate hobe.
3. Ebar Actions e build hole `app-release.apk` **signed** hobe. Oi APK user der dao (debug APK noy).
4. Oi APK ekbar login korle `SecurityLog` e `SIG_SEEN` e tomar official signature dekha jabe. Oita copy kore Apps Script > Project Settings > Script Properties e `ALLOWED_SIG_SHA256` naam e boshao.
5. Tarpor `SECURITY_MODE` = `enforce` koro. Ekhon: onno signature-er (repack kora) app, debugger/Frida detect hole **login ar session block**; admin rooted phone e dhukte parbe na.
6. `strict` mode e root/emulator o shob user er jonno block hoy. Kichu teacher er phone (custom ROM) false-positive hote pare, tai age `SecurityLog` dekho.

## Ja ekhono nei (sotti bolchi)
- **Play Integrity API** (Google Play diye proman je app/device asol). Eta payment app er shobcheye shokto stor. Er jonno app Google Play Store e thakte hobe (tomar Play Console + Cloud project). Tumi GitHub theke APK dile eta cholbe na.
- **Certificate pinning** (nirdisto certificate-er public key lock kora). Apps Script/Google er certificate bar bar bodlay, bhul pin dile **shob user er app bondho** hoye jay, tai ami ei-ta test chhara boshai ni.
- **Screenshot block (FLAG_SECURE):** bondho rakha hoyeche, karon tumi screenshot diye support/debug koro.
- Keu jodi APK bhenge **signature check ta app theke muche** fele, tobuo server **tar signature "asol" noy** dekhe refuse korbe (stor 2 + enforce). Server e missing `security` pathale-o refuse hoy.

---
# v25 – ek phone / ek Banglar Shiksha ID / screenshot bondho

## 1. Screenshot ar screen recording bondho (release APK e)
- Release build e app er shob screen **screenshot ar screen recording e kalo** ashe. Recent apps preview o lukano thake.
- **Debug APK e bondho noy**, jate tumi test kore screenshot dite paro. User der shobshomoy **signed release APK** dao, debug na.
- Ar ekta phone camera diye onno phone theke chhobi tola ba rooted phone er tool thamano jay na.

## 2. Ek phone = ek account
- Ager moto: ekta account ekta phone e lock (DEVICE_LOCKED).
- **Notun:** ekta phone e **duto alada app account** login/register korte parbe na. Dwitiyo account e error: *"This phone already has an account / is already used by another account"* (code `DEVICE_IN_USE`).
- Phone bodlale ba purono account soriye notun dite hole admin **Reset device** koro (ager moto).
- Notun user Sheet e `active` korle device lock khule jay (ager moto), tai activation er por prothom je login kore se-i phone ta pay.

## 3. Ek Banglar Shiksha ID = ek app user (ar ek user = ek ID)
- User portal e sign in korle app **sign-in form e lekha ID ta read-only dhore rakhe** (kono kichu bodle na, captcha ke chhoy na).
- Portal sign-in sofol hole app server e jonay (`bind_portal_id`). Server:
  - **Prothombar:** oi ID ta ei account er sathe link kore (`portal_bound_id` column, Users sheet e nijei toiri hoy).
  - **Pore onno ID** dile: *"linked to a different Banglar Shiksha ID"* bole **user ke sign out kore dey**.
  - **Onno user er ID** dile: *"ID already linked to another account"*, sign out.
- **Admin kivabe ID bodlabe:** Users sheet e oi user er `portal_bound_id` cell ta **khali kore dao**. Porer bar je ID diye portal login korbe seta link hobe.
- Eta ekta school lock er moto kaj kore (ek user ek-i portal ID, tai ek school). `SecurityLog` e PORTAL_ID_MISMATCH / PORTAL_ID_IN_USE likha thake.

## Shimabodhota (sotti bolchi)
- ID ta app **portal sign-in page theke form submit er shomoy read kore**. Portal er page structure bodle ei dhora bondho hote pare; tokhon bind hoy na (kono user block hoy na), ar ager ID thaklei bind hoy.
- Jodi user **ei notun version install korar age-i portal e sign in kora**, tahole prothom bar portal logout kore abar sign in korle ID dhora porbe.
- Modified app (signature check bad dewa) e client check bypass kora jay, tobe enforce mode e server signature dekhe refuse kore.
