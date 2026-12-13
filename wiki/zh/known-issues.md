# 已知问题

## IDEA 2025.3 及更早版本可能漏掉部分 `this(...)` 和 `super(...)`

在 Java 类的声明处对类名按 `⌘B`，可能看不到某些 `this(...)` 或 `super(...)` 调用。例如，`Foo` 有一个 Lombok 生成的无参构造器，另一个构造器通过 `this()` 调用它。我们在 IDEA 2025.3 里查找 `Foo` 的用法时，搜到了 `new Foo()`，却没搜到那行 `this()`。

查类名时，Constructor Lens 只给 IDEA 找到的构造器用法加标记，不会再搜一遍来补齐漏掉的结果。从 [IDEA 2026.1](https://youtrack.jetbrains.com/issue/IDEA-354817) 起，IDEA 支持从类名查构造器的用法，能找到更多这样的调用。
