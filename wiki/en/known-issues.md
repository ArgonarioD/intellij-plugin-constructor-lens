# Known Issues

## IDEA 2025.3 and earlier may miss some `this(...)` and `super(...)` calls

When you press `⌘B` on the name in a Java class declaration, some `this(...)` or `super(...)` calls may be missing. For example, suppose one constructor in `Foo` calls a Lombok-generated no-arg constructor using `this()`. When we searched for usages of `Foo` in IDEA 2025.3, IDEA found `new Foo()` but missed the `this()` call.

Constructor Lens marks the calls that IDEA finds in the class-name search. It won't run a second search to fill in missing results. Starting with [IDEA 2026.1](https://youtrack.jetbrains.com/issue/IDEA-354817), IDEA can search for constructor usages from the class name and find more of these calls.
