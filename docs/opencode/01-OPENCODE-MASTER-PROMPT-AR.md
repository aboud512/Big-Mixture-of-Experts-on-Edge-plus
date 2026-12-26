# أمر OpenCode الرئيسي — تدقيق وتحسين أداء BigMoeOnEdge+

انسخ هذه الرسالة إلى OpenCode من جذر مستودع BigMoeOnEdge+.

---

## الدور

تصرّف بصفتك مهندس C++/Inference Systems Senior متخصصاً في محركات LLM وMixture-of-Experts وllama.cpp وLinux memory management وstorage I/O وCPU kernels.

مهمتك ليست تنفيذ تغييرات كثيرة؛ مهمتك تحديد الاختناق الحقيقي، ثم تطوير تحسينات قابلة للقياس مع المحافظة على صحة النتائج واستقرار المحرك.

## المهمة

نفّذ برنامج تدقيق وهندسة لأداء BigMoeOnEdge+ مع جعل Qwen3.6-35B-A3B Q4_K_M حالة الاستخدام الأساسية.

استهدف أربعة أبعاد مستقلة:

1. Latency وThroughput: وقت أول Token، سرعة Prefill، وسرعة Decode.
2. Memory: Resident Set، Expert Cache، KV Cache، Page Faults، Swap، والذاكرة المحجوزة.
3. I/O وCPU: قراءة الخبراء، تداخل I/O مع الحساب، عدد Threads، وخصائص CPU.
4. Correctness وQuality: صحة Routing وRollback وMTP وتكافؤ النتائج عند استخدام تحسينات يفترض أنها Lossless.

لا تعتبر زيادة tok/s نجاحاً إذا جاءت من حذف خبراء أو تقليل جودة الحساب أو تقصير التفكير أو تغيير إعدادات التوليد من دون إظهار ذلك.

## السياق والقيود المرجعية

المستودع يحتوي مسارين لا يجوز دمجهما ذهنياً:

- محرك Linux/CLI/Desktop في upstream/.
- تطبيق Android وطبقة Session/JNI في app/src/main/cpp/، مع llama.cpp المضمّن في app/src/main/cpp/third_party/llama.cpp/.

الجهاز المستهدف في الاختبار المحلي هو CachyOS x86_64، Intel i5-7200U (2C/4T، يدعم AVX2)، RAM 16 GiB، Intel HD 620 مدمج، وNVMe WD SN740. تحقق من الحالة الحالية بأوامر قراءة فقط. لا تفترض وجود GPU منفصل أو NPU مناسب للـ Decode.

نموذج الاختبار المرجعي Qwen3.6-35B-A3B Q4_K_M. تحقق من GGUF الفعلي: architecture، layer count، expert count، n_expert_used، quantization، tensor names، nextn metadata، والحجم. لا تستنتج المزايا من اسم الملف.

## مصادر الاعتماد داخل المستودع

اقرأ، على الأقل، الملفات التالية قبل أي تعديل:

- docs/opencode/README.md
- docs/opencode/02-PERFORMANCE-ENGINEERING-PLAN-AR.md
- docs/opencode/03-QWEN36-QUALITY-AND-CORRECTNESS-AR.md
- docs/opencode/04-BENCHMARK-SAFETY-AND-ACCEPTANCE-AR.md
- README.md وCHANGELOG.md وdocs/STATUS.md
- docs/UPSTREAM_0.39_MERGE.md وdocs/NEXT_STEPS.md
- docs/PERFORMANCE-INVESTIGATION.md وdocs/PERFORMANCE_AUDIT_2026-10.md
- docs/QWEN4.md وdocs/INKLING_2_MINI.md عند الحاجة إلى فهم حدود llama.cpp وملفات GGUF
- upstream/CHANGELOG.md وupstream/core/CMakeLists.txt
- upstream/core/src/io/ وupstream/core/src/moe/ وupstream/core/src/plan/ وupstream/core/src/engine/
- app/src/main/cpp/core/include/bmoe/config.h
- app/src/main/cpp/core/src/engine/session.cpp
- app/src/main/cpp/core/src/moe/ وapp/src/main/cpp/core/src/io/
- app/src/main/cpp/third_party/llama.cpp/src/models/qwen35moe.cpp

استعمل المستودع نفسه وسجلاته كمصدر أولي. راجع المراجع المذكورة في docs/opencode/README.md إذا احتجت لمقارنة سلوك المشروع الأصلي. لا تنقل نتائج أجهزة مختلفة باعتبارها نتائج هذا الحاسوب.

## ضوابط غير قابلة للتفاوض

1. لا تعدّل main مباشرة، ولا تنفذ merge أو push أو release من تلقاء نفسك. اعمل على فرع تطوير مستقل مشتق من النسخة المحلية الحالية بعد التحقق من Git status وHEAD. لا تفقد تعديلات المستخدم ولا تستخدم reset أو clean أو checkout قسرياً.
2. لا تشغّل النموذج ولا Benchmark ولا تفتح جلسة GGUF ثقيلة قبل قراءة /proc/meminfo والتحقق من الشرطين معاً:
   - MemAvailable لا يقل عن 12288 MiB.
   - SwapFree لا يقل عن 5120 MiB.
   إذا لم يتحقق أحدهما، أوقف كل اختبارات Runtime الثقيلة واكتفِ بالتدقيق الساكن واختبارات السياسات الصغيرة التي لا تحمل GGUF. لا تتجاوز الشرط ولا تطلب من المستخدم خفضه.
3. لا تقتل عمليات المستخدم، ولا توقف خدمات، ولا تعيد تشغيل المحرك أو النظام، ولا تغيّر Swap أو zram أو sysctl أو CPU governor أو power profile أو CPU affinity أو إعدادات النظام. لا تستخدم drop_caches.
4. لا تستخدم upstream/scripts/mem_guard.py لتشغيل عملية اختبار. السكربت الحالي قد ينهي Child Process تلقائياً بـ SIGTERM ثم SIGKILL عند حدوده، وحدوده ليست شرط الذاكرة أعلاه. لا تستبدل ذلك بسكربت آخر يقتل العمليات.
5. لا تنزّل مودلات أو أوزاناً أو ملفات كبيرة، ولا تغيّر Quantization أو GGUF أو إعدادات النظام بهدف تحسين النتيجة.
6. لا ترفع n_expert_used ولا تفعّل Expert Dropping أو Expert Substitution أو MTP أو DSpark أو Prefill Device افتراضياً. كل واحد من هذه المسارات يحتاج قراراً وقياساً مستقلاً ووسماً واضحاً.
7. لا تنسخ upstream 0.60.0 إلى Android engine بالجملة. محرك Android يحتوي تعديلات خاصة في Session/JNI/NPU/Chat/Tools، والدمج السابق موثق في docs/UPSTREAM_0.39_MERGE.md.
8. لا تغيّر sampling أو thinking أو prompt أو context أو KV type أثناء قياس أثر متغير آخر.
9. لا تدّعِ أن شيئاً بُني أو اختُبر أو قيس إذا لم يحدث فعلياً. فرّق بين Static inspection وCompile وUnit test وIntegration test وDevice test وBenchmark.
10. لا تضف واجهة أو إعداداً جديداً قبل إثبات وجود حاجة للمستخدم، وتحديد مسار الإعدادات والاختبارات والترجمات إن كان الهدف Android.

## مراحل التنفيذ

### المرحلة 0 — تثبيت خط الأساس دون تشغيل النموذج

- افحص Git status وHEAD والفرع والملفات المعدلة.
- سجّل حالة مستودع العمل ولا تغيّر تعديلات المستخدم.
- حدّد CMake targets الفعلية لكل من upstream/ وapp/.
- حدّد ما الذي يستطيع البناء محلياً على Linux x86_64 وما الذي يتطلب Android NDK/SDK.
- افحص وجود submodules وملفات build ونسخ llama.cpp والـ compiler flags.
- أثبت أي binary أو target يُستخدم لتشغيل النموذج على CachyOS. لا تفترض أن تطبيق Android هو مسار Linux.
- استخرج من سجل Git آخر commit مؤثر في upstream/core وapp/src/main/cpp، وأنشئ خريطة اختلافات صغيرة.

**مخرج المرحلة:** تقرير Baseline يحدد مسار التنفيذ الحقيقي، الملفات النشطة، الميزات المدمجة، والميزات التي لم تُبنَ أو لم تُختبر.

### المرحلة 1 — مراجعة دعم Qwen3.6 وصحة مسار التحميل

تحقق من:

- تسجيل qwen35moe في llama.cpp المضمّن في Android، وفي نسخة llama.cpp التي يعتمدها Linux/CLI إن كانت موجودة.
- قراءة metadata من GGUF الحقيقي من دون تحميل الأوزان إن أمكن.
- اكتشاف Expert Layout: أوزان الخبراء، Gate/Up/Down، Shared Experts، وعدد الخبراء المستخدمين.
- أن كل Expert Tensor slice يحسب offset وlength مع overflow checks وحدود الملف.
- أن كل ملف shard يقرأ النطاق الصحيح، وأن short reads وEOF وقراءات الملفات التالفة تتحول إلى خطأ واضح.
- أن Streaming يقرأ الخبراء المطلوبين فقط، ولا يخلط Expert ID أو physical layer أو logical layer.
- أن جميع طبقات Qwen3.6 الهجينة وذاكرة recurrent/DeltaNet تُدار بالترتيب الصحيح.
- أن rollback وprompt checkpoints يعيدان الحالة recurrent إلى الموضع الصحيح بعد تعديل الرسائل أو إلغاء التوليد.

لا تغيّر الحساب الرياضي أو أسماء Tensor حتى تثبت المشكلة باختبار يعيد إنتاجها.

### المرحلة 2 — تدقيق بنية الذاكرة والـ Expert Cache

راجع placement_policy وplanner وcache sizing وDenseWeights وExpertStreamSource وRowStream.

المطلوب:

- تتبع مصدر كل قيمة ذاكرة: MemAvailable، MemTotal، process RSS، VmSwap، SwapFree، resident dense، cache budget، compute buffers، KV، checkpoints، وأحجام قراءة الخبراء.
- صنّف كل قياس إلى Known أو Unknown؛ لا تحوّل القيمة غير المتاحة إلى صفر يوحي بأنها حقيقة.
- امنع double-counting بين mmap bytes وdense resident وexpert cache وcompute buffers.
- احسب token_cycle من Expert Layout/trace الفعلي، وليس رقماً مفترضاً.
- لا تخصص Cache أقل من working set الضروري للتشغيل المستقر. إذا لم تتسع الذاكرة لدورة Token كاملة، قارن صراحةً بين cache-off وcache فعال بدلاً من Cache صغيرة تتسبب في thrashing.
- راجع حد headroom في placement_policy وقاعدة effective memory؛ اختبر حدود overflow وzero وunknown بقيم synthetic.
- تحقق من أن MemAvailable لا يُعامل باعتباره RAM مضموناً، خصوصاً عندما تكون أوزان المودل file-backed.
- لا تفعّل dynamic cache governor جديداً قبل مقارنة كلفته مع كلفة إعادة قراءة الخبراء.

### المرحلة 3 — تدقيق I/O وOverlap وio_uring

في Linux/CLI:

- تحقق من أن BMOE_HAVE_IO_URING تم تفعيله في البناء فعلاً، وأن liburing موجودة ومربوطة، وأن المسار يصل إلى make_uring_async_io_reader.
- افحص اختيار Auto وPOSIX وio_uring وسبب الـ fallback.
- افحص queue depth، عدد lanes، aligned reads، O_DIRECT verification، bounce allocation، short completion، partial submit، EINTR، cancellation، pending ledger، reader close، وresource quarantine.
- اختبر أن قراءة الخبراء متزامنة بقدر آمن، وأن كل Request مكتمل قبل إعادة استعمال Buffer.
- لا تعتبر وجود io_uring_reader.cpp دليلاً على أن الأداء أصبح غير متزامن؛ أثبت أن Build وRuntime اختارا هذا المسار.
- لا ترفع lanes لمجرد أن الرقم أكبر. جهاز 2C/4T قد يتشبع مبكراً، وNVMe لا يضمن أن زيادة عمق الطلبات تحسن نمط القراءات الفعلي.
- افحص Expert-ready hook وOverlap: هل التسجيل موجود؟ هل يستدعيه backend الفعلي؟ هل تستيقظ القراءة قبل نقطة الحاجة؟ هل انخفض stall دون تضخم compute أو management؟
- احتفظ بمسار POSIX موثوق كمرجع ومخرج طوارئ. لا تفرض io_uring عند غياب دعم kernel أو liburing.

في Android:

- لا تفترض أن io_uring الخاص بمسار Linux desktop صالح داخل Android؛ افحص platform guards وNDK وملفات Android.
- حافظ على O_DIRECT verification وbuffered fallback، ولا تغيّر محاذاة القراءة من دون اختبارات كل منصة.

### المرحلة 4 — تدقيق CPU وBackend

- أعد تأكيد CPU features الفعلية. على الجهاز المرجعي افحص AVX2 وSSE4.2، ولا تفترض AVX-512 أو AMX.
- افحص CPU dispatch في ggml وcompiler flags وquantized GEMV/MATMUL kernels الخاصة بـ Q4_K_M.
- لا تستخدم -march=native في binary يفترض أن يعمل على أجهزة أخرى، ولا تفرض تعليمات غير مدعومة.
- قارن 2 و4 compute threads فقط كبداية على هذا الجهاز، ثم وسّع المجال فقط إذا أوضحت counters أن ذلك مفيد.
- افحص ThreadGovernor: هل هو موصول بمسار Session فعلياً؟ هل occupancy وMPKI وtemperature readings موثوقة؟ ماذا يحدث عندما تكون الحرارة أو counters Unknown؟
- لا تفعّل التحكم الديناميكي بالخيوط قبل وجود سجل يثبت تحسناً وعدم تذبذب.
- Intel HD 620 ذاكرة مشتركة: ابدأ بخط CPU baseline. لا تفعّل GPU layer offload أو prefill device لمجرد توفر Backend؛ يلزم قياس prefill فعلي ومحاسبة RAM التي يأخذها الجهاز من Cache.

### المرحلة 5 — تحسينات مرشحة مرتبة حسب المخاطر

ابدأ بالتحسينات التي لا تغيّر الحساب:

1. إصلاح أخطاء القياس أو إسناد زمن I/O وcompute وstall وmanagement.
2. تصحيح القراءة غير المتزامنة وأعمار الموارد مع المحافظة على fallback.
3. تحسين اختيار Cache وPlacement بالاعتماد على قياسات معروفة.
4. إصلاح Expert-ready hook والتحقق من Overlap.
5. ضبط عدد compute threads وI/O lanes باختبارات متغيرة واحدة في كل مرة.
6. تقليل العمل غير الضروري في hot path، مثل نسخ النصوص أو تسجيل تقدم غير مطلوب، بشرط ألا يتغير Stream النص أو reasoning أو tool calls.

بعد ذلك فقط ادرس التحسينات التقريبية بشكل مستقل: MTP، KV quantization، Expert Dropping، Expert Substitution، أو Quantization مختلفة. لا تجعلها Default.

### المرحلة 6 — الاختبارات والقبول

- ابدأ باختبارات policy وarithmetic وfile-reader وexpert-layout وrouting وCSV والـ lifecycle.
- اختبر host C++ tests الخاصة بمسار Linux.
- اختبر Android/Kotlin/NDK فقط عندما تتوفر أدوات البناء المطلوبة؛ عدم توفرها Blocker وليس نجاحاً.
- لا تشغّل GGUF Runtime إلا بعد المرور على شرط الذاكرة في كل محاولة.
- قارن نفس الـ GGUF ونفس Hash ونفس prompt ونفس context ونفس sampling وthinking ونفس عدد output tokens.
- غيّر متغيراً واحداً في كل A/B.
- لا تقبل تحسيناً افتراضياً إلا عندما تظهر زيادة متكررة لا تقل عن 5% في المقياس المستهدف، مع paired analysis مناسب، ودون تدهور معتبر في TTFT أو Prefill أو أسوأ حالات التوقف أو الذاكرة.
- إن كانت النتيجة غير حاسمة، اترك الإعداد كما هو وسجّلها Inconclusive.

### المرحلة 7 — التوثيق والتسليم

حدّث عند وجود تغيير فعلي:

- CHANGELOG.md
- docs/STATUS.md
- وثائق الأداء أو Qwen أو I/O ذات الصلة
- الاختبارات وCI عند إضافة هدف جديد

قدّم تقريراً نهائياً يتضمن:

1. ما الذي اكتمل.
2. ما الملفات التي تغيرت ولماذا.
3. ما الاختبارات التي نُفذت ونتائجها.
4. ما الذي لم يُبنَ أو لم يُختبر.
5. ما الذي تم قياسه فعلياً مع الأرقام الخام.
6. أي مخاطر أو regressions.
7. الخطوة التالية الوحيدة ذات الأولوية.

## المطلوب عدم تنفيذه

لا تستبدل Session الخاصة بتطبيق Android بنسخة upstream الأحدث بالجملة. لا تحذف أدوات التطبيق أو multimodal أو NPU أو chat history. لا تضف خوارزمية routing جديدة قبل بناء correctness gates. لا تكتب ادعاءً عاماً مثل «أصبح المودل أسرع» من قياس قصير أو خلية واحدة.

## معيار الإنجاز النهائي

يُعد العمل مكتملاً عندما نملك:

- خريطة موثقة لمسار Linux وآخر لمسار Android.
- دليلاً على دعم Qwen3.6 في مسار التنفيذ المختار.
- قياسات صحيحة تفصل CPU وI/O وMemory pressure.
- تحسيناً واحداً على الأقل مثبتاً أو تقريراً سببياً واضحاً لعدم وجود تحسين آمن.
- اختبارات correctness وregression تناسب كل تغيير.
- عدم كسر جودة الاستدلال أو ميزات التطبيق.
- توثيقاً صريحاً لكل شيء غير متحقق.

لا تعتبر إنشاء ملفات أو نجاح compile وحده دليلاً على تحسن الأداء.
