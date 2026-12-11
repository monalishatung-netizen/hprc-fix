# Purono app bondho + Banglar Shiksha link bodlano (v27)

Shob user er data **ek-i Google Sheet** e thake, tai app er koyta version bhasha na. Sheet ar Apps Script ek-i thake, shudhu **kon app version Sheet er sathe kotha bolte parbe** sheta tumi ঠিক koro.

## 1. Notun Apps Script boshao (age eta)
1. `google-apps-script/Code.gs` (ba alada deya `Code.gs`) diye Apps Script er `Code.gs` **replace** koro.
2. Admin password ager dhap (`setupAdminOnce`) age kora na thakle SECURITY_SETUP_BN.md dekho.
3. **Deploy > Manage deployments > Edit > New version > Deploy.** (URL ager-i thakbe.)

## 2. Notun APK (v27) toiri koro
GitHub e zip push → Actions → `app-release.apk` (signed). Eta download link e rakho (GitHub Release ba Google Drive "anyone with link").

## 3. Admin panel e config set koro (Remote AppConfig)
| Field | Ki dibe |
|---|---|
| **Portal URL** | Banglar Shiksha link. Bodlale shob **notun-version** app **~40 second e** nije portal reload kore notun link e jay |
| **APK download URL** | Notun APK er link (purono app er message e dekhabe) |
| **Latest version name** | `1.0.27` |
| **Update message** | Chaile nijer likha (khali rakhle default message jabe) |
| **Minimum version code** | **Ekhon-i 27 dio na** (dekho nicher dhap) |

## 4. Dhire dhire purono app bondho kora (JARA update koreni tader lockout hobe)
1. Prothome **Minimum version code = 1** (default), kono kichu block hoy na. User der notun APK install korte bolo.
2. Jokhon besirbhag user update kore felechhe, **Minimum version code = 27** (notun APK er code) koro.
3. Server tokhon theke **27 er kom** shob app ke refuse kore:
   - **Login/Register:** message dekhay (ar APK link thakle sheta message e thake).
   - **Cholte thaka session:** user ke sign out kore message shoho.
   - **Version-i na pathano ekdom purono app:** o kom (0) dhora hoy, tai o block hoy.
4. Notun app (27+) e ekta bondho na-hobe-emon "Update required" dialog o ashe jodi config e version kom.
5. Ar ekbar block korte chaile abar bariye (jemon 28) dio. **Pharak:** Minimum e bhul boro number dile *shobai* block hobe, tai exact notun version code-i dio.

## 5. Ja hoy na
- User ke **nijer hate** notun APK install korte hobe; Play Store chhara kono app nijei update hoy na.
- Ager shob build-e version code chhilo `1`; v14 theke ami proti version e barachhi. Tai min = 27 dile ager shob (1, 14–26) block.
- Banglar Shiksha **domain bodle** gele app er kichu script (tool gulo page chene) bhenge jete pare; ek-i domain er onno path hole thik cholbe.
- Jara app bodle server theke alada kore nijer client baniye nibe tader version bhul pathate pare. Tader rukhte **SECURITY_SETUP_BN.md er signature (ALLOWED_SIG_SHA256 + enforce)** use koro.
