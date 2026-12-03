# R8 已开启（release 默认 shrinker），此处只放必须的保底规则。
# 应用内的规则/日志序列化是手写 JSON，没有反射，因此不需要 keep 模型类。

# 保留行号，便于崩溃栈定位（配合 renamesourcefileattribute 隐藏真实文件名）
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Compose 的 consumer rules 已随 AAR 提供；协程库自带规则。
# 仅忽略编译期注解，避免 R8 因缺失注解类而告警。
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlinx.coroutines.**
