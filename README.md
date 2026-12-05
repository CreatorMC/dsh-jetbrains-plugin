# DSH

Open DeepSeek Harness in an IDE tool window. Start a locally installed DSH command or connect to a running server.
Use the context menus in the editor and Project view to add file, folder, and line-range references to a DSH draft.
The plugin does not bundle the DSH service.

在 IDE 工具窗口中使用 DeepSeek Harness。你可以启动本机已安装的 DSH 命令，或连接正在运行的服务。
通过编辑器和项目视图的右键菜单，可将文件、目录或所选代码的行范围作为引用添加到 DSH 草稿。插件不内置 DSH 服务。

## Connect to DeepSeek Harness

Open **Settings → Tools → DeepSeek Harness** and choose one of the following:

- **Local startup:** enter or browse for the DSH command. Windows supports a `.cmd` launcher; on macOS and Linux,
  select the DSH executable or an executable script (not a shell command line).
- **Remote connection:** enter the Web address of a running DeepSeek Harness server. Use HTTPS on untrusted networks.

Apply the settings and open the **DeepSeek Harness** tool window. If automatic startup is disabled, use **Start** or
**Connect** in settings instead.

For local startup, leave **DSH_HOME directory** empty to inherit the `DSH_HOME` environment variable from the IDE.
If the variable is unset or blank, DSH uses `~/.dsh` on Windows, macOS, and Linux. Entering or selecting a directory
takes precedence. Existing saved paths stay configured; clear the field and apply the settings to use the inherited value.

## Tool window shortcuts

In the **DeepSeek Harness** tool window, open **⋮** and choose **Open in Browser** to open the current local or remote
Harness entry in your system browser, or **Open Plugin Settings** to configure it. The browser action is disabled
until the current session has an address.

Under **⋮ → Title Bar Buttons**, check either action to show its icon to the left of **⋮**. Uncheck it to hide the icon.
Both commands remain in the menu, and your choices are remembered across projects.

## 从 IDE 插入引用后输入中文

插件为每个内嵌 JCEF 浏览器尝试启用输入法修复，不按操作系统、IDE 构建号或 JCEF 版本筛选。使用 JetBrains 离屏输入法适配器时：

- 从 IDE 插入文件或目录引用后，不移动光标直接输入中文，首字接在引用之后。
- 如果主动选中一段文字再输入，首字只替换选中的部分，未选中的内容不变。

使用原生窗口输入，或组件没有可安全接管的输入法监听器时，插件保留原有输入行为。

## Build and install from disk

With JDK 21, run `./gradlew test buildPlugin` (Windows: `.\gradlew.bat test buildPlugin`). In the IDE, go to
**Settings → Plugins → ⚙ → Install Plugin from Disk…** and select the ZIP from `build/distributions/` without unpacking it.

[Report an issue](https://github.com/CreatorMC/dsh-jetbrains-plugin/issues) · [MIT License](LICENSE)
