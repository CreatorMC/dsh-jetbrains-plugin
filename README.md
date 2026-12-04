# IntelliJ Platform Plugin Template

[![Twitter Follow](https://img.shields.io/badge/follow-%40JBPlatform-1DA1F2?logo=twitter)](https://twitter.com/JBPlatform)
[![Developers Forum](https://img.shields.io/badge/JetBrains%20Platform-Join-blue)][jb:forum]

## Local DeepSeek Harness settings

In **Settings → Tools → DeepSeek Harness**, select local startup and enter or browse for the
DSH command. Windows supports a `.cmd` launcher; on macOS and Linux, select the DSH executable
or an executable script (not a shell command line).

Leave **DSH_HOME directory** empty to use the `DSH_HOME` environment variable inherited by the IDE.
If the variable is unset or blank, DSH uses `~/.dsh` on Windows, macOS, and Linux. Entering or
selecting a directory takes precedence over the variable. Existing saved paths stay configured;
clear the field and apply the settings to switch back to the inherited value.

## Tool window shortcuts

In the **DeepSeek Harness** tool window, open **⋮** and choose **Open in Browser** to open the current
local or remote Harness entry in your system browser, or **Open Plugin Settings** to configure it.
The browser action is disabled until the current session has an address.

Under **⋮ → Title Bar Buttons**, check either action to show its icon to the left of **⋮**. Uncheck
it to hide the icon. Both commands remain in the menu, and your choices are remembered across projects.

## Windows 上从 IDE 插入引用后输入中文

在目标 IDEA 2025.3.6.2 的离屏浏览器内，插入文件或目录引用后可直接输入中文，不必先移动光标。主动重新选择一段文字时，组字仍替换选中的部分。修复不依赖诊断开关；其他平台和未匹配的 IDE/JCEF 版本继续使用平台原有输入路径。见[适用范围及验收](docs/diagnostics/jcef-ime-fix.md)。

## 临时 BUG 排查：中文组字覆盖引用（DSH-IME）

仅供定位首个中文覆盖 IDE 引用的问题，**默认不开启**，不是修复。无需断点或打开 DevTools。

1. 开发沙箱：在 `Run IDE with Plugin` 运行配置的环境变量里加 `DSH_TRACE_DRAFT_IME=1`，点 **Run** 重新启动沙箱。也可在 PowerShell 中运行：
   ```powershell
   $env:DSH_TRACE_DRAFT_IME = '1'
   .\gradlew.bat runIde
   ```
   若安装诊断 ZIP 到已有 IDE，在**该 IDE** 的 **Help → Edit Custom VM Options** 另起一行添加 `-Ddsh.trace.draftIme=true` 并重启。不要开启 JCEF 全量 verbose 日志。
2. 在一次性空草稿里从 IDE 插入同一条短引用，15 秒内按原方式输入第一个中文，中途不要切到日志。确认这轮是否覆盖后，在**发生问题的 IDE** 中用 **Help → Show Log in Explorer** 找 `idea.log`，筛选 `[DSH-IME]`。
3. 只分享同一 `id` 的 `ARM`、紧邻 `IME` 的 `SEL`（可能没有）、`IME`、`END` 和“覆盖/正常”。`ARM.units` 含尾随空格，`cacheAtDispatch` 是投递前的缓存快照；`SEL.reported` 是 CEF 回调范围；`IME.replace` 是此次 `ImeSetComposition` 真正收到的第三个参数，`compositionSelection` 只是组字串内的光标。`t` 来自同一 JVM 的单调时钟。仅保留首个调用前最近 12 条回调；不记录正文、路径、拼音或候选词。

记录在首个组字调用后一次输出；15 秒无组字、再次插入、主文档导航或销毁浏览器也会结束本轮。`UNAVAILABLE`/没有 `IME` 不等于 `[-1,-1]`。空稿插入长度 `N` 后，`replace=[0,N]` 表示 Java 显式传入整段；`[-1,-1]` 仅表示本次未显式指定整段。两者均不能单独判定选区最初是谁设的。

移除环境变量或 VM 选项并重启即可关闭。源码中搜索 `BUG 排查` / `DSH-IME` 可找到探针及接入点；诊断仅适用能核对 OSR 适配器与委托实例的 IDE，无法匹配时不改变输入途径。

[选区同步对照与复现步骤](docs/diagnostics/jcef-ime-selection.md)：区分旧范围造成的误删与用户重新选中引用后的正常替换。

## Plugin template structure

A generated project contains the following content structure:

```
.
├── .run/                   Predefined Run/Debug Configurations
├── build/                  Output build directory
├── gradle
│   ├── wrapper/            Gradle Wrapper
├── src                     Plugin sources
│   ├── main
│   │   ├── kotlin/         Kotlin production sources
│   │   └── resources/      Resources - plugin.xml, icons, messages
├── .gitignore              Git ignoring rules
├── build.gradle.kts        Gradle build configuration
├── gradle.properties       Gradle configuration properties
├── gradlew                 *nix Gradle Wrapper script
├── gradlew.bat             Windows Gradle Wrapper script
├── README.md               README
└── settings.gradle.kts     Gradle project settings
```

In addition to the configuration files, the most crucial part is the `src` directory, which contains our implementation
and the manifest for our plugin – [plugin.xml][file:plugin.xml].

> [!NOTE]
> To use Java in your plugin, create the `/src/main/java` directory.

## Plugin configuration file

The plugin configuration file is a [plugin.xml][file:plugin.xml] file located in the `src/main/resources/META-INF`
directory.
It provides general information about the plugin, its dependencies, extensions, and listeners.

You can read more about this file in the [Plugin Configuration File][docs:plugin.xml] section of our documentation.

If you're still not quite sure what this is all about, read our
introduction: [What is the IntelliJ Platform?][docs:intro]

$H$H Predefined Run/Debug configurations

Within the default project structure, there is a `.run` directory provided containing predefined *Run/Debug
configurations* that expose corresponding Gradle tasks:

| Configuration name | Description                                                                                                                                                                         |
|--------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Run Plugin         | Runs [`:runIde`][gh:intellij-platform-gradle-plugin-runIde] IntelliJ Platform Gradle Plugin task. Use the *Debug* icon for plugin debugging.                                        |
| Run Tests          | Runs [`:test`][gradle:lifecycle-tasks] Gradle task.                                                                                                                                 |
| Run Verifications  | Runs [`:verifyPlugin`][gh:intellij-platform-gradle-plugin-verifyPlugin] IntelliJ Platform Gradle Plugin task to check the plugin compatibility against the specified IntelliJ IDEs. |

> [!NOTE]
> You can find the logs from the running task in the `idea.log` tab.

## Publishing the plugin

> [!TIP]
> Make sure to follow all guidelines listed in [Publishing a Plugin][docs:publishing] to follow all recommended and
> required steps.

Releasing a plugin to [JetBrains Marketplace](https://plugins.jetbrains.com) is a straightforward operation that uses
the `publishPlugin` Gradle task provided by
the [intellij-platform-gradle-plugin][gh:intellij-platform-gradle-plugin-docs].

You can also upload the plugin to the [JetBrains Plugin Repository](https://plugins.jetbrains.com/plugin/upload)
manually via UI.

## Useful links

- [IntelliJ Platform SDK Plugin SDK][docs]
- [IntelliJ Platform Gradle Plugin Documentation][gh:intellij-platform-gradle-plugin-docs]
- [IntelliJ Platform Explorer][jb:ipe]
- [JetBrains Marketplace Quality Guidelines][jb:quality-guidelines]
- [IntelliJ Platform UI Guidelines][jb:ui-guidelines]
- [JetBrains Marketplace Paid Plugins][jb:paid-plugins]
- [IntelliJ SDK Code Samples][gh:code-samples]

[docs]: https://plugins.jetbrains.com/docs/intellij

[docs:intro]: https://plugins.jetbrains.com/docs/intellij/intellij-platform.html?from=IJPluginTemplate

[docs:plugin.xml]: https://plugins.jetbrains.com/docs/intellij/plugin-configuration-file.html?from=IJPluginTemplate

[docs:publishing]: https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html?from=IJPluginTemplate

[file:plugin.xml]: ./src/main/resources/META-INF/plugin.xml

[gh:code-samples]: https://github.com/JetBrains/intellij-sdk-code-samples

[gh:intellij-platform-gradle-plugin]: https://github.com/JetBrains/intellij-platform-gradle-plugin

[gh:intellij-platform-gradle-plugin-docs]: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html

[gh:intellij-platform-gradle-plugin-runIde]: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-tasks.html#runIde

[gh:intellij-platform-gradle-plugin-verifyPlugin]: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-tasks.html#verifyPlugin

[gradle:lifecycle-tasks]: https://docs.gradle.org/current/userguide/java_plugin.html#lifecycle_tasks

[jb:github]: https://github.com/JetBrains/.github/blob/main/profile/README.md

[jb:forum]: https://platform.jetbrains.com/

[jb:quality-guidelines]: https://plugins.jetbrains.com/docs/marketplace/quality-guidelines.html

[jb:paid-plugins]: https://plugins.jetbrains.com/docs/marketplace/paid-plugins-marketplace.html

[jb:quality-guidelines]: https://plugins.jetbrains.com/docs/marketplace/quality-guidelines.html

[jb:ipe]: https://jb.gg/ipe

[jb:ui-guidelines]: https://jetbrains.github.io/ui