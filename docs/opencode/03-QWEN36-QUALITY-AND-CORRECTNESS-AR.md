# صحة الاستدلال وجودة الإجابات — Qwen3.6-35B-A3B

## 1. الهدف

رفع السرعة من دون تغيير ما يحسبه المودل عند استخدام التحسينات التي يُفترض أنها Lossless.

القاعدة الأساسية:

**لا يُقبل تحسين الأداء على أنه Lossless إلا إذا غيّر طريقة وصول الأوزان أو جدولة العمل، لا هوية الأوزان أو عدد الخبراء أو عمليات الحساب أو ترتيب الحالة المنطقية.**

أما MTP وKV quantization وExpert Dropping وSubstitution وTop-k reduction فهي حالات لها خصائص مختلفة ويجب اختبارها والإفصاح عنها منفصلة.

## 2. حقائق معمارية يجب التحقق منها محلياً

Qwen3.6-35B-A3B المرجعي يستخدم architecture باسم qwen35moe، ويتكون من 40 طبقة و256 Routed Experts، ويختار 8 خبراء موجّهين ضمن إعداد النموذج المرجعي مع وجود Shared Expert.

يجب قراءة GGUF نفسه والتأكد من:

- general.architecture.
- block_count.
- expert_count.
- expert_used_count.
- عدد الطبقات التي تحتوي Expert tensors فعلياً.
- Tensor names وshapes للـ gate/up/down والـ shared experts.
- وجود nextn_predict_layers.
- وجود Tensor block.40 الخاص بـ NextN إن كان الملف يحتوي MTP.
- Quantization لكل Tensor إذا كان مختلطاً.
- Shards وأحجامها وتطابق metadata بينها.

لا تفترض أن كل نسخة تحمل اسم Qwen3.6 هي ملف واحد أو نفس Quantization أو نفس MTP layout.

الملف التالي موجود في نسخة llama.cpp المضمّنة في Android ويجب اعتباره نقطة بداية للتدقيق، لا إثباتاً كافياً لاختبار Runtime:

app/src/main/cpp/third_party/llama.cpp/src/models/qwen35moe.cpp

## 3. تصنيف التغييرات حسب أثرها على الجودة

| الميزة | التصنيف الأولي | شرط القبول |
|---|---|---|
| Expert Streaming مع نفس الأوزان | يفترض Lossless | مقارنة مع Resident reference واختبارات القراءة |
| I/O overlap | يفترض Lossless | تأكيد عدم تغيير عمليات الحساب وحالة الجلسة |
| io_uring مقابل POSIX | يفترض Lossless | قراءة bytes مطابقة مع lifecycle آمن |
| Cache policy | يفترض Lossless حسابياً | لا تسقط أي Expert مطلوب ولا تغيّر routing |
| عدد Threads | يفترض Lossless | لا data races ولا اختلاف غير مفسر في النتائج |
| GPU/CPU backend | قد يختلف عددياً | اختبار numerics ومخرجات، وعدم فرضه Default بلا دليل |
| KV cache quantization | Approximate/قد يغير النتائج | تقييم جودة وذاكرة وسرعة على سياق طويل |
| MTP | Exact verification مع caveat عددي | لا يُفترض byte-identical مع التوليد العادي |
| Expert Dropping | Lossy | جودة مستقلة، لا يفعّل افتراضياً |
| Expert Substitution | Lossy/cache-dependent | جودة مستقلة ووسم صريح |
| تقليل n_expert_used | Lossy | يقارن بعدد الخبراء الافتراضي للمودل |
| تغيير GGUF quantization | Approximate | اختبار جودة وذاكرة وسرعة مستقل |

## 4. Expert routing وStreaming

المتطلبات:

1. لا تغيّر قيمة n_expert_used الافتراضية للمودل.
2. لا تستبدل Expert مفقوداً بآخر في Cache من دون أن يكون ذلك مساراً تقريبياً معلناً.
3. لا تتجاوز Expert مطلوباً بسبب ضغط الذاكرة.
4. لا تستخدم cache-hit policy لتغيير قرار Router.
5. إذا فشلت قراءة Expert، أوقف Token/turn برسالة خطأ واضحة. لا تستخدم بيانات قديمة من Buffer كأنها وزن صحيح.
6. لا تسمح لـ Short Read أن يتحول إلى Tensor ناقص أو zeros صامتة.
7. يجب أن يثبت الاختبار أن Expert ID وLayer ID وoffsets تتطابق بين trace وGGUF وruntime.
8. لا تجعل unknown routing data يساوي routing فارغاً أو expert count = 0.

استخدم اختبارات expert_layout وfile_reader وmoe_gates وrouting الموجودة فعلاً في المستودع، وأضف regression test صغيراً لأي bug يظهر.

## 5. Qwen3.6 نموذج هجين

Qwen3.6 يجمع مسارات attention وrecurrent/DeltaNet ضمن معمارية هجينة. لذلك صحة إدارة الحالة مهمة بقدر صحة قراءة الأوزان.

راجع:

- ترتيب الطبقات الفعلي.
- recurrent state لكل sequence.
- الـ sequence IDs وpositions في batches.
- context checkpoints.
- rollback عند تعديل رسالة أقدم.
- cancellation في منتصف Prefill أو Decode.
- نهاية session وإغلاق contexts.
- عدم إعادة استعمال state من turn سابق عند فشل أو إلغاء turn.

الـ checkpoint أو rollback الذي يحافظ على KV فقط ويتجاهل recurrent state ليس صحيحاً لهذا النوع من النماذج. تحقق من آلية llama.cpp المستخدمة ومن sequence count metadata قبل تعديلها.

## 6. MTP في Qwen3.6

### 6.1 اكتشاف الدعم

المشروع الأصلي يذكر أن بعض GGUF العادية لـ Qwen3.6، ومنها بعض Q4_K_M، تحتوي NextN/MTP block داخلياً، وأنها قد تحمل nextn_predict_layers = 1 وTensors باسم blk.40.nextn.*.

لكن لا تعتمد على اسم quantization أو ملحق اسم الملف. افحص GGUF الفعلي.

في كود BigMoeOnEdge+ توجد SpecConfig وDraftSource::mtp وحقول MTP؛ افحص إعدادات الـ UI/JNI والـ native bridge ومسار Session وتأكد من أن الميزة موصولة على النسخة المستهدفة.

### 6.2 لماذا قد لا يسرّع

MTP يضيف حساباً للـ draft head وقد يزيد عدد الخبراء الذين يقرأهم التحقق الواسع. على مسار Streaming، قراءة اتحاد Expert sets لعدة Tokens قد تكون أكبر من الوفر المتوقع من الحساب المجمع.

يجب أن تقيس:

- draft tokens.
- accepted tokens.
- acceptance rate.
- rejected drafts.
- extra expert read bytes.
- draft compute time.
- verify time.
- net decode throughput.
- memory overhead.
- first-token latency.

لا تعتمد على سرعة لحظية أو عدد Tokens المقبولة وحده.

### 6.3 لماذا قد تختلف الإجابة نصياً

التحقق يقبل draft فقط عندما يطابق token الهدف وفق قاعدة التحقق المستخدمة، لكن التحقق على batch عريض قد يغيّر ترتيب العمليات العائمة مقارنة بحساب Token منفرد. لذلك لا تضمن أن MTP سيطابق النص غير speculative حرفياً في كل Backend.

على Qwen3.6 وثّق المشروع الأصلي اختلافاً مبكراً بين plain decode وMTP في اختبار محدد، مع اتفاق عروض Draft متعددة فيما بينها. هذا ليس دليلاً على أن المودل أصبح أفضل أو أسوأ، بل اختلاف عددي/تنفيذي يجب تقييمه بشكل مستقل.

**سياسة القبول:** MTP يبقى Opt-in. لا تجعل MTP Default في Android أو Linux لمجرد أن GGUF يحتوي NextN. يجب أن يكون أسرع بوضوح في الاختبار المستهدف، ويجب ألا يظهر تدهوراً مهماً في معيار الجودة.

## 7. Expert Dropping وSubstitution

إعداد drop_cold_frac الافتراضي في config هو صفر. حافظ عليه.

التجارب السابقة في المشروع الأصلي أظهرت تحسناً في throughput عند إسقاط بعض الطلبات على خبراء غير موجودين في Cache، لكنها لا تكفي لإعلان أن الجودة محفوظة:

- أحد اختبارات الجودة على Qwen3.6 استخدم 15 سؤال GSM8K فقط.
- النتيجة لم تستطع استبعاد regression صغير.
- اختبار Throughput كان على جهاز آخر وإعداد مختلف.
- عدد الخبراء المحذوفين يعتمد على حالة Cache، ولذلك قد يختلف من run لآخر.

لا تستخدم نتيجة 15 سؤالاً لتبرير Default عام. إذا أُعيد اختبار هذا المسار:

- احتفظ بمرجع drop-off.
- سجّل الخبراء والـ routings التي تم إسقاطها.
- قارن نفس prompts وsame session state.
- اختبر الحساب، اللغة العربية، اتباع التعليمات، البرمجة، التلخيص، والسياق الطويل.
- اعرض النسبة الفعلية للرُّوتات التي تم إسقاطها وليس فقط قيمة threshold.
- لا تسمِّه Lossless.

## 8. KV Cache وQuantization

BigMoeOnEdge+ يملك إعدادات مستقلة لنوع K ونوع V في بعض المسارات، مع q8_0 كإعداد افتراضي موثق في سجل الدمج السابق، واحتفاظ NPU prefill بـ f16 في المسار الذي تم التحقق منه حينها.

لا تغيّر الأنواع الحالية ضمن تحسين Expert Cache أو I/O.

إذا كان الهدف تقليل الذاكرة:

1. قِس KV bytes الفعلية عند سياقات مختلفة.
2. قارن f16 وq8_0 على نفس النموذج والـ prompt وcontext.
3. اختبر model outputs على المهام المرجعية.
4. افحص fallback الفعلي إذا رفض Backend نوع V.
5. اكتب في telemetry النوع المطلوب والنوع الفعلي بعد fallback.

لا تستنتج أن تقليل KV سيزيد Decode throughput؛ قد تكون المشكلة في Expert reads أو CPU kernels وليس KV.

## 9. مجموعة اختبارات جودة

أنشئ أو استخدم مجموعة محلية ثابتة من prompts لا تحتاج تنزيل بيانات ضخمة. افصل النتائج حسب المجال:

- العربية: فهم سؤال، شرح، تلخيص، واتباع تعليمات.
- الإنجليزية: تعليمات متعددة الخطوات والتلخيص.
- الرياضيات: مسائل بإجابة قابلة للتصحيح آلياً.
- البرمجة: توليد وتصحيح كود مع اختبارات قابلة للتنفيذ.
- Long context: استرجاع حقائق من بداية سياق طويل.
- Structured output: JSON صالح ومطابقة Schema.
- Tool use: اختيار الأداة وتمرير arguments صحيحة، إذا كان الاختبار على تطبيق Android/Server يدعمها.

استخدم Greedy decoding للمقارنة الحتمية متى أمكن، وثبّت prompt template وseed والإعدادات. احتفظ بالمخرجات الكاملة ولا تقارن answer score فقط.

### معايير التقييم

- Exact match للمهام ذات الإجابة المحددة.
- Unit tests للكود الناتج بدلاً من الانطباع العام.
- JSON/schema validation.
- Instruction adherence rubric ثابت.
- Arabic factual completeness ووضوح الإجابة.
- عدد حالات الرفض أو التوقف أو التكرار غير المقصود.
- Token count وlength حتى لا يبدو الاختبار ناجحاً بسبب إجابات أقصر.

لا تخلط اختلافات MTP العددية مع regression ناتج من Expert Dropping أو KV quantization. اختبر متغيراً واحداً كل مرة.

## 10. معيار الجودة النهائي

لا يقبل التغيير على أنه تحسين عام إلا إذا تحقق كل ما يلي:

- لا يوجد Expert silently skipped.
- لا يوجد corrupted/short read يُعامل كوزن صالح.
- لا يوجد recurrent-state rollback bug.
- جميع الاختبارات ذات الصلة ناجحة.
- تحسينات I/O/Cache/Threads لا تسبب اختلافاً حسابياً غير متوقع.
- أي Approximation تبقى اختيارية ومعلنة.
- لا يوجد تدهور كبير أو منتظم في مجموعة الجودة.
- يذكر التقرير بوضوح حدود الاختبار وحجمه وما لم يتم اختباره.
