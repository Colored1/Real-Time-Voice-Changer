# CAPJI Voice — Real-Time Voice Changer (Android)

مغيّر صوت مباشر لأندرويد: أصوات جاهزة، تحكم يدوي، تسجيل ومشاركة، زر عائم، عربي/English.

## تحميل التطبيق
1. افتح صفحة **Releases** في هذا المستودع.
2. حمّل `app-debug.apk` على هاتفك (أندرويد 8 أو أحدث).
3. اضغط على الملف، واسمح بالتثبيت من هذا المصدر.

## وضع الألعاب (Game mode)
يجعل الألعاب وتطبيقات المكالمات تسمع صوتك المغيَّر، بدون روت، عبر تطبيق **Shizuku** (أندرويد 13+، تم اختباره على محاكي 13 و14 و15 و16).
خطوات التجهيز موجودة داخل التطبيق.

- بعض الهواتف (مثل بعض أجهزة Huawei) لا تسمح بذلك.
- لا يوجد ضمان أن أنظمة مكافحة الغش في كل لعبة تقبله. استخدمه على مسؤوليتك.
- بعد إعادة تشغيل الهاتف شغّل Shizuku من جديد.

## Audio pipeline
`Mic (Oboe) → High-pass + Noise gate → PSOLA pitch/formant → EQ → Compressor → Reverb → Limiter → Monitor / WAV`

- `app/src/main/cpp/dsp` — portable C++ DSP (also tested on a PC)
- `app/src/main/cpp/AudioEngine.cpp` — Oboe full-duplex, low-latency mode
- `dsp-tests` — `cmake -S dsp-tests -B build && cmake --build build && ./build/dsp_tests`

Every push to `main` runs the tests, builds `app-debug.apk` and publishes a Release.
The committed `app/debug.keystore` is a public test key; use your own private key for a store release.
