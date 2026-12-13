# Constructor Lens

[English](README.md)

**一眼找到对象在哪儿创建，直接跳到给属性传值的实参。**

Constructor Lens 在 IntelliJ IDEA 原生用法弹窗里加了一个 **Show Constructor Usages（显示构造器用法）** 筛选。查类名时，不用从一堆导入和类型引用里找构造点；查属性时，也不用跳到调用处再数它是第几个参数。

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

| 发布线 | IntelliJ IDEA | 功能 | 可安装版本 |
| --- | --- | --- | --- |
| **Modern `0.2.x`** | **2025.3–2026.3** | Java、`record`、Lombok，以及 Kotlin 主构造器查找和实参跳转（K2）。 | `0.2.0` |
| **Legacy `0.1.x`** | **2024.1–2025.2** | Java、`record` 和 Lombok。 | `0.1.0` |

两条发布线使用同一个插件 ID，手动安装时请选与 IDEA 版本对应的 ZIP。各版本的具体说明见[已知问题](wiki/zh/known-issues.md)。

## 安装和上手

1. 按 IDEA 版本选择安装包：Modern `constructor-lens-0.2.0.zip` 或 Legacy `constructor-lens-0.1.0.zip`。
2. 在 IntelliJ IDEA 打开 **Settings → Plugins → ⚙ → Install Plugin from Disk…**，选中 ZIP，重启 IDE。
3. 把光标放在类名或属性的**声明处**。macOS 上按 **⌘B**，也可以在 **Find Action（查找操作）** 里运行 **Show Usages（显示用法）**。
4. 用 **Show Constructor Usages** 单独显示或隐藏构造器结果，不影响普通的读写用法。

## 从源码构建

用 JDK 21 运行 Gradle。两条发布线各自使用对应版本的 IDEA SDK：

```bash
./gradlew :buildPlugin         # Modern，生成 Java 21 字节码
./gradlew :legacy:buildPlugin  # Legacy，生成 Java 17 字节码
```

Modern 的安装包在 `build/distributions/`，Legacy 的安装包在 `legacy/build/distributions/`。Gradle 会按需获取 SDK。

## 作者

[ArgonarioD](mailto:argonariod@outlook.com)
