# CAPJI Voice — Real-Time Voice Changer (Android)

مغيّر صوت مباشر لأندرويد: أصوات جاهزة، تحكم يدوي، تسجيل ومشاركة، زر عائم، عربي/English.

## تحميل التطبيق
1. افتح صفحة **Releases** في هذا المستودع.
2. حمّل `app-debug.apk` على هاتفك (أندرويد 8 أو أحدث).
3. اضغط على الملف، واسمح بالتثبيت من هذا المصدر.

## حدود مهمة
- أندرويد لا يسمح لتطبيق بتمرير صوته إلى ميكروفون تطبيق آخر (ألعاب، مكالمات).
  الزر العائم يبدّل الأصوات أثناء السماع والتسجيل، لكن الطرف الآخر لا يسمع الصوت المغيَّر.
- التأخير الفعلي يعتمد على الهاتف. السماعة السلكية أسرع بكثير من البلوتوث.

## Audio pipeline
`Mic (Oboe) → High-pass + Noise gate → PSOLA pitch/formant → EQ → Compressor → Reverb → Limiter → Monitor / WAV`

- `app/src/main/cpp/dsp` — portable C++ DSP (also tested on a PC)
- `app/src/main/cpp/AudioEngine.cpp` — Oboe full-duplex, low-latency mode
- `dsp-tests` — `cmake -S dsp-tests -B build && cmake --build build && ./build/dsp_tests`

Every push to `main` runs the tests, builds `app-debug.apk` and publishes a Release.
The committed `app/debug.keystore` is a public test key; use your own private key for a store release.
