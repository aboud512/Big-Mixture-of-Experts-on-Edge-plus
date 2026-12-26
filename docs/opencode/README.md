# حزمة هندسية لتحسين الأداء والجودة — BigMoeOnEdge+

**تاريخ التدقيق:** 2026-12-26  
**النطاق:** إعداد خطة هندسية قابلة للتنفيذ بواسطة OpenCode، وليست ادعاءً بأن تحسينات الأداء نُفذت أو قِيست.  
**الفرع:** docs/qwen36-opencode-performance-roadmap-2026-12-26

## الهدف

تقديم تعليمات هندسية منظّمة لتحسين سرعة واستقرار وجودة تشغيل نماذج Mixture-of-Experts، مع جعل Qwen3.6-35B-A3B حالة الاختبار المرجعية، من دون التضحية بجودة المودل أو تغيير سلوكه بصمت.

هذه الحزمة لا تطلب من OpenCode تنفيذ تحسينات عمياء. تبدأ بتحديد مسار التنفيذ الفعلي، وتدقيق الكود الموجود، ثم تعالج الاختناق الذي تثبته القياسات فقط.

## ملفات الحزمة

| الملف | الاستخدام |
|---|---|
| [01 — أمر OpenCode الرئيسي](01-OPENCODE-MASTER-PROMPT-AR.md) | الرسالة الشاملة الجاهزة لإرسالها إلى OpenCode |
| [02 — الخطة الهندسية للأداء](02-PERFORMANCE-ENGINEERING-PLAN-AR.md) | مجالات التحسين، الأولويات، الملفات ذات الصلة، وما يجب عدم تكراره |
| [03 — الجودة وصحة Qwen3.6](03-QWEN36-QUALITY-AND-CORRECTNESS-AR.md) | قواعد المحافظة على دقة الإجابات واختبارات MTP وExpert Routing |
| [04 — القياس والسلامة ومعايير القبول](04-BENCHMARK-SAFETY-AND-ACCEPTANCE-AR.md) | بروتوكول A/B، حدود الذاكرة، القياسات المطلوبة، وشروط قبول التغيير |

ابدأ بالملف 01؛ فهو يربط بقية الملفات ويحدد ترتيب التنفيذ.

---

## خلاصة التدقيق الأولي

### 1. يوجد مساران مختلفان داخل المستودع

يجب عدم الخلط بينهما:

- **محرك Linux/CLI/Desktop:** يقع ضمن مجلد upstream/. هذا هو المسار الذي يجب تدقيقه أولاً عند استهداف تشغيل النموذج على CachyOS والحاسوب x86_64.
- **تطبيق Android:** يقع ضمن app/src/main/cpp/core/ مع llama.cpp المضمّن تحت app/src/main/cpp/third_party/llama.cpp/. هذا المسار يحتوي طبقة Session وJNI وواجهة Android وخصائص خاصة بالتطبيق.

وجود الملف في upstream/ لا يعني أنه مدمج في محرك Android. ونجاح بناء CLI على Linux لا يثبت نجاح APK أو تشغيله على هاتف.

### 2. حالة المستودع عند التدقيق

- مستودع العمل: https://github.com/aboud512/Big-Mixture-of-Experts-on-Edge-plus
- فرع المصدر الذي تمت مراجعته: main
- HEAD عند التدقيق: 4598e03fd0639c8339cb376d28a782e827fe084b
- رسالة commit: Prepare upstream I/O and memory guard improvements
- المشروع الأصلي: https://github.com/Helldez/BigMoeOnEdge
- HEAD للمشروع الأصلي عند التدقيق: 2ff9086c3ed04df300ea7ea0f4045193082deaf2

المشروع الأصلي كان عند الإصدار 0.60.0، بينما سجل مجلد upstream/ داخل مستودع BigMoeOnEdge+ يصف قاعدة أقدم 0.39.0 وتعديلات محلية عليها. لا تعتبر مجلد upstream/ نسخة تلقائية من HEAD الحالي للمشروع الأصلي، ولا تنسخ ملفات الإصدار الجديد إليه بالجملة.

### 3. عناصر موجودة بالفعل ويجب تدقيقها قبل إضافة بدائل

في مجلد upstream/ توجد إضافات حديثة في commit المذكور، من بينها:

- قارئ I/O غير متزامن وواجهة AsyncIOReader.
- مسار io_uring خاص بـ Linux عند البناء مع BMOE_HAVE_IO_URING.
- مسار POSIX بديل واختيار Backend مركزي.
- QuarantineBudget وQuarantineRuntime لإدارة عمر موارد الطلبات غير المنتهية.
- Placement Policy لتحديد mmap أو streaming وحجم Expert Cache.
- ThreadGovernor كتجربة للتحكم بعدد خيوط التنفيذ.
- اختبارات lifecycle وpartial-submit وquarantine وreader.

لا تكرر هذه المكونات قبل التحقق من أنها مبنية ومتصلة بمسار التشغيل الفعلي، وأن اختبارات التنفيذ الحقيقية تعمل على Linux. وجود الملف وحده ليس دليلاً على استخدامه.

في محرك Android توجد بالفعل ملفات ومفاهيم مهمة، منها:

- app/src/main/cpp/third_party/llama.cpp/src/models/qwen35moe.cpp
- app/src/main/cpp/core/src/moe/expert_stream_source.cpp
- app/src/main/cpp/core/src/moe/row_stream.cpp
- app/src/main/cpp/core/src/io/file_reader.cpp
- app/src/main/cpp/core/src/engine/session.cpp
- app/src/main/cpp/core/src/engine/prefill_path.cpp
- app/src/main/cpp/core/include/bmoe/config.h

ويحتوي config.h على إعدادات MTP وN-gram وDSpark وExpert Dropping؛ لذلك المطلوب هو التحقق من التكامل والسلوك، لا افتراض أن هذه الخصائص غير موجودة.

### 4. تحذير الذاكرة

يوجد الملف upstream/scripts/mem_guard.py. هذا ليس مراقباً للقراءة فقط: عند حدوده الحالية يستطيع كتابة Stop File وإنهاء العملية التابعة باستخدام SIGTERM ثم SIGKILL.

لا تستخدمه لتشغيل اختبارات النموذج أو إدارة عمليات المستخدم. حدوده أيضاً لا تمثل شرط الذاكرة المطلوب في هذه الحزمة. راجع ملف 04.

---

## حالة Qwen3.6-35B-A3B

المعلومات المرجعية التي يجب التحقق منها محلياً من ملف GGUF المستخدم:

- Architecture: qwen35moe.
- 40 طبقة.
- 256 Expert في إعداد النموذج المرجعي.
- 8 خبراء موجّهين في كل Routing افتراضي.
- بعض نسخ GGUF العادية تتضمن كتلة NextN/MTP؛ لا تفترض ذلك من اسم الملف وحده، بل اقرأ metadata وأسماء Tensor.
- نسخة Q4_K_M المرجعية في مستودع GGUF العام حجمها المعلن قرابة 20.5 GB. هذا ليس بديلاً عن قراءة حجم الملف الفعلي لدى المستخدم.

وجود qwen35moe.cpp في النسخة المضمّنة مؤشر دعم معماري، لكنه لا يثبت أن بناء التطبيق الحالي أو مسار MTP أو Streaming يعمل مع ملف GGUF المحدد. يجب إثبات التحميل والتوليد والاختبارات لكل مسار على حدة.

## الجهاز المرجعي للخطة

المواصفات المعروفة وقت إعداد هذه الحزمة:

- CachyOS x86_64.
- Intel Core i5-7200U، نواتان وأربعة Threads.
- RAM بحجم 16 GiB.
- Intel HD Graphics 620 مدمج ويشارك ذاكرة النظام.
- WD SN740 NVMe بسعة 256 GB.
- نموذج Qwen3.6-35B-A3B Q4_K_M مخزّن محلياً في مجلد النماذج.

هذه المواصفات سياق لتحديد التجارب، ويجب إعادة قراءة ما يمكن تأكيده بأوامر تشخيص للقراءة فقط قبل أي اختبار. لا تفترض أن نتائج أجهزة Android أو Apple Silicon أو أجهزة x86 ذات 8 أنوية تنطبق عليه.

## المراجع الفنية

المراجع أدناه من المشروع الأصلي، وتستخدم لفهم التصميم والنتائج لا لنسخ الأرقام باعتبارها ضماناً:

- [Qwen3.6-35B-A3B — model card](https://huggingface.co/Qwen/Qwen3.6-35B-A3B)
- [Qwen3.6 GGUF collection and quantization sizes](https://huggingface.co/ggml-org/Qwen3.6-35B-A3B-GGUF)

- [Benchmark method](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/benchmark-method.md)
- [Cache sizing](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/cache-sizing.md)
- [MTP decoding](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/mtp.md)
- [Qwen3.6 desktop benchmark](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/bench-data/2026-07-24-desktop-qwen36/findings.md)
- [Expert dropping quality check](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/bench-data/2026-07-22-drop-quality/findings.md)
- [Pinned dense weights A/B](https://github.com/Helldez/BigMoeOnEdge/blob/main/docs/bench-data/2026-07-21-pinned-dense-ab/findings.md)

## حدود هذه الحزمة

هذه الملفات توثّق التدقيق الأولي وخطة OpenCode. لم يتم ضمن إعدادها تعديل محرك الاستدلال، أو بناء APK، أو تشغيل GGUF، أو إجراء Benchmark على الحاسوب. لا توجد نتيجة أداء جديدة ولا نسبة تسريع مضمونة.
