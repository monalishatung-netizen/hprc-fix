# PB-SMS HPRC পরীক্ষার তালিকা (Test Candidate v12)

এই ZIP-টি পরীক্ষা করার জন্য তৈরি করা হয়েছে। Android ফোনে পরীক্ষা না হওয়া পর্যন্ত এটিকে Production/Final Build বলা হচ্ছে না।

## ১. HPRC Scan
1. HPRC Tool খুলে Import Students চাপুন।
2. Category নির্বাচন করুন: Formative / Summative / LPCD / BCO / DPLS।
3. Term/Phase নির্বাচন করুন; Subject/Skill চাইলে লিখুন।
4. SCAN চাপুন। ক্যামেরা পুরো স্ক্রিনে খুলবে।
5. CAPTURE PAGE চাপুন। OCR Review dialog-এ ছাত্রের তথ্য এবং পাওয়া প্রতিটি mark/grade/response দেখুন। ভুল থাকলে সেখানেই edit করে Save Reviewed Data চাপুন।
6. একই ছাত্রের পরের page scan করুন। একই Roll + Name বা Student Code পাওয়া গেলে নতুন row না হয়ে আগের row update হচ্ছে কি না দেখুন।
7. Export চাপুন। Combined XLSX বেছে সব Sheet পরীক্ষা করুন; তারপর Separate Workbooks ZIP বেছে ZIP খুলে Formative/Summative/LPCD/BCO/DPLS-এর আলাদা XLSX পরীক্ষা করুন।

## ২. Individual Scan
1. Banglar Shiksha Portal-এ marks entry page খুলুন।
2. যে ছাত্রের row-তে কাজ করবেন, সেই row-এর input box-এ tap করুন।
3. Individual Scan খুলে Term/Subject নির্বাচন করুন (DPLS-এ Term নেই)।
4. SCAN চাপলে camera পুরো স্ক্রিনে খুলবে; পুরো ফর্ম ফ্রেমে রেখে CAPTURE & FILL চাপুন।
5. শুধু নির্বাচিত row-তে সঠিক field পূরণ হচ্ছে কি না দেখুন। Portal-এর final Submit নিজে না করা পর্যন্ত হবে না।

## ৩. HPRC Register Scan
1. HPRC Tool-এর HPRC Register Scan option চালু করুন।
2. পুরো Register page scan করুন।
3. Review dialog-এ সব পাওয়া category যাচাই করুন এবং Save Reviewed Data চাপুন।
4. Excel-এ একই ছাত্রের একটিই row হচ্ছে কি না দেখুন।

## ৪. বিশেষভাবে যাচাই করুন
- Formative: F1A–F1C, F2A–F2C, F3A–F3C
- Summative: Term I/II/III; ফাঁকা score Excel-এ 0
- LPCD: POI, AOI, PA, EA, FOA, LG, SLD — প্রতিটির 3 phase
- BCO: 10 item + Teacher's Overall Perception; A/B/C/D grade
- DPLS: 15 skill; A/B/C/D grade; কোনো Term/Phase নেই
- Portal Fill: bottom popup-এ class/subject/term/category এবং Total/Filled/Remaining count দেখুন; Pause দিয়ে Auto Fill বন্ধ রেখে Resume করুন; Auto Fill-এর পর final submit যেন auto না হয়
- Pause/Resume এখানে Auto Fill শুরু হওয়ার আগে hold করে; চলমান fill script মাঝপথে থামায় না।

## ৫. যাচাইয়ের সীমাবদ্ধতা
- এই পরিবেশে Android SDK/Gradle toolchain এবং network access ছিল না; তাই সম্পূর্ণ Android APK build বা device camera/WebView পরীক্ষা করা যায়নি।
- OCR parser ও Individual parser Kotlin stub দিয়ে compile/smoke-test করা হয়েছে; Excel exporter থেকে 7-sheet XLSX তৈরি করে XML/openpyxl দিয়ে structure পরীক্ষা করা হয়েছে। এগুলো পূর্ণ Android build-এর বিকল্প নয়।
- Register Scan-এর আলাদা entry point আছে, কিন্তু register form-এর নিজস্ব layout-specific coordinate/parser এখনো আসল register image দিয়ে যাচাই করা হয়নি; নীচের shared recognizers ব্যবহার করে।
- BCO-এর দশটি item-এর আসল printed label/order এই ZIP বা উদ্ধারযোগ্য পূর্বের context-এ পাওয়া যায়নি। তাই OCR-এ পাওয়া row label সংরক্ষণ করা হয়; exact form অনুযায়ী মিলিয়ে দেখতে হবে।
- Register Scan-এর আলাদা UI route আছে, কিন্তু আসল Register form-এর আলাদা coordinate/layout parser এখনো বাস্তব ফর্মের ছবি দিয়ে যাচাই হয়নি।
- Portal Fill-এর Pause/Resume Auto Fill শুরু হওয়ার আগে hold করে; চলমান JavaScript fill মাঝপথে থামাতে পারে না।
- Gradle wrapper JAR এই archive-এ নেই। অন্তর্ভুক্ত GitHub Actions workflow runner-এ Gradle 8.9 ইনস্টল করে build করে; লোকাল `./gradlew` চালাতে standard wrapper setup লাগবে।

পরীক্ষায় কোনো ভুল হলে সংশ্লিষ্ট ফর্মের পরিষ্কার ছবি, কোন Class/Term/Category এবং কী ভুল ফল এসেছে—এই তিনটি তথ্যসহ পাঠাও।
