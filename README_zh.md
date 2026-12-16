# Constructor Lens

[English](README.md)

[![在 JetBrains Marketplace 查看 Constructor Lens](https://img.shields.io/badge/JetBrains%20Marketplace-Constructor%20Lens-6B57FF?logo=jetbrains)](https://plugins.jetbrains.com/plugin/37318-constructor-lens)

**一眼找到对象在哪儿创建，直接跳到给属性传值的实参。**

Constructor Lens 在 IntelliJ IDEA 原生用法弹窗里加了一个 **Show Constructor Usages（显示构造器用法）** 筛选。查类名时，不用从一堆导入和类型引用里找构造点；查属性时，也不用跳到调用处再数它是第几个参数。

![在原生用法弹窗中区分 Java 构造调用、构造器引用和普通类型引用](assets/screenshots/java-constructor-usages.png)

更多截图：[从 Java record 组件找实参](assets/screenshots/java-record-arguments.png) ·
[从 Lombok 字段找实参](assets/screenshots/lombok-constructor-arguments.png) · [定位 Kotlin 命名实参](assets/screenshots/kotlin-named-arguments.png)。

## 可以查什么？

| 光标放在声明处的… | 能找到什么 |
| --- | --- |
| Java 类名 | Java 默认构造器、`record` 隐式构造器和 Lombok 生成的构造器用法。 |
| Java `record` 组件，或由 Lombok 生成构造器初始化的字段 | 直接跳到调用处给这个字段传值的实参。支持 `@Value`、`@Data`、`@AllArgsConstructor`、`@RequiredArgsConstructor` 等生成的构造器。 |
| Kotlin 类名 | 主构造器的用法，和普通类引用分开看。 |
| Kotlin 主构造器里的 `val` 或 `var` | 跳到传给该属性的实参，命名参数也能定位。普通类和数据类都适用。 |

比如有一个 `record User(String name, int age) {}`，调用方式如下：

```java
var user = new User("Ada", 37);
```

在 `User` 上查用法，可以找到这处构造调用；在 `age` 上查用法，选中结果就直接跳到 `37`。换成 Kotlin 的 `User(age = 37, name = "Ada")` 也一样，实参顺序调了也不会跳错。

## 发布线

| 发布线 | IntelliJ IDEA | 功能 | 版本 |
| --- | --- | --- | --- |
| **Modern `0.2.x`** | **2026.1.1–2026.3** | Java、`record`、Lombok，以及 Kotlin 主构造器查找和实参跳转（K2）。 | `0.2.1` |
| **Legacy `0.1.x`** | **2024.1–2026.1 初版** | Java、`record` 和 Lombok。 | `0.1.2` |

两条发布线使用同一个插件 ID，Marketplace 会提供与当前 IDE 兼容且已通过审核的最新版本。
Legacy 的构造器筛选按钮也可能出现在没有构造器结果的弹窗里，不影响普通用法。各版本的具体说明见[已知问题](wiki/zh/known-issues.md)。

## 安装和上手

[![从 Marketplace 安装](https://img.shields.io/badge/Install%20from-Marketplace-2D7D46?logo=intellijidea)](https://plugins.jetbrains.com/plugin/37318-constructor-lens)

1. 在 IntelliJ IDEA 打开 **Settings → Plugins → Marketplace**，搜索 **Constructor Lens**，点击 **Install**，按提示重启。
2. 把光标放在类名或属性的**声明处**。macOS 上按 **⌘B**，也可以在 **Find Action（查找操作）** 里运行 **Show Usages（显示用法）**。
3. 用 **Show Constructor Usages** 单独显示或隐藏构造器结果，不影响普通的读写用法。

## 从源码构建

用 JDK 21 运行 Gradle。两条发布线各自使用对应版本的 IDEA SDK：

```bash
./gradlew :buildPlugin         # Modern，生成 Java 21 字节码
./gradlew :legacy:buildPlugin  # Legacy，生成 Java 17 字节码
```

Modern 的安装包在 `build/distributions/`，Legacy 的安装包在 `legacy/build/distributions/`。Gradle 会按需获取 SDK。

## 作者

[ArgonarioD](mailto:argonariod@outlook.com)
