# DSH — DeepSeek Harness in JetBrains IDEs

[简体中文](README.md) | [English](README.en.md)

Open [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) (DSH) in an IDE tool window and use context menus to attempt to add project file, directory, or selected-line references to a draft. Maintained by CreatorMC, this plugin can start an existing local DSH command or connect to a running DSH Web server. **It does not bundle or install the DSH service.**

## Why I built this plugin

When writing a DSH draft, I wanted to reference the file I was working on or a few selected lines without manually entering paths and line numbers. I also wanted to choose my own `DSH_HOME` for local startup. I built this lightweight IDE integration to make both easier.

## Features

- **Local or remote:** Open a local DSH Web interface or connect to an existing server in the **DeepSeek Harness** tool window. Start or connect automatically when the window first appears, or do it manually.
- **Draft references:** Right-click a file, folder, or editor selection to reference an item inside the project, for example `@src/Main.kt:12-18`. Line numbers are 1-based and include both endpoints. The plugin attempts to insert reference text into the current DSH draft; it **does not paste source code or send the message for you**.
- **Tool window shortcuts:** Use the **⋮** menu to open the current entry in your system browser or open plugin settings. Under **⋮ → Title Bar Buttons**, you can pin either action to the title bar. The browser action is available only when the current session has an entry URL.

Reference actions apply to local files inside the project directory; a code-snippet reference requires a nonempty, single-caret selection in an editable file. Draft insertion depends on an available embedded browser and an editable draft on the current page, so it may not succeed every time. You can optionally copy reference text to the system clipboard when adding a reference (off by default); if enabled, copying may occur even when draft insertion fails.

## Installation and requirements

- The embedded Web UI requires an IDE runtime with JCEF support. The declared minimum IDE build is `252.25557`; the default development and test target is IntelliJ IDEA `2025.3.6.2`. This does not mean every JetBrains IDE, OS, and JCEF combination has been tested.
- Local mode requires a separately installed [DSH](https://github.com/deepseek-ai/deepseek-harness) command; remote mode requires a reachable DSH Web server. This plugin does not bundle or automatically install DSH.
- To install from source, use JDK 21 to build the ZIP as described under **Development and build**. In the IDE, choose **Settings → Plugins → ⚙ → Install Plugin from Disk…** and select `build/distributions/DSHJetbrainsPlugin-0.1.0.zip` **without unpacking it**. JDK 21 is required to build from source; individual plugin users need not install it separately.

## Quick start

1. Open **Settings → Tools → DeepSeek Harness** and choose a connection mode:
   - **Local startup:** Enter or browse for the DSH command. Windows can use a `.cmd` launcher; on macOS/Linux, choose an executable or executable script, not a full shell command line. Leave the startup port blank to choose an available port automatically.
   - **Remote connection:** Enter the full HTTP(S) Web address of a running DSH server. Use HTTPS on untrusted networks.
2. Apply the settings and open the **DeepSeek Harness** tool window on the right. By default, startup or connection occurs when the tool window first becomes visible, **not merely when you open a project**. If you disable automatic startup, use **Start** or **Connect** in settings. When essential settings are missing, the tool window offers a link to configure them.
3. Right-click an eligible file, folder, or selection in the Project view or editor, then choose the corresponding **Add … Reference to DSH Draft** action. References use project-relative paths; directories end in `/`, paths with whitespace are quoted, and selections have a `:start-end` line range. If no reference appears in the draft, check that the tool window browser and the page's draft editor are available.

For local startup, leave **DSH_HOME directory** empty to inherit `DSH_HOME` from the IDE process. If it is unset or blank, DSH itself uses its default directory, `~/.dsh`. Enter or select a directory to override the inherited value.

## Remote URLs and privacy

Remote URLs must use HTTP(S), have a valid host, and contain no embedded username or password. **Connect** in settings lets you try an unsaved address in the current project; **Apply** saves settings shared across projects in the same IDE.

When you save an address, the scheme, host, port, and path go into ordinary settings. The query and fragment (for example, `?token=…#chat`) go into the IDE's Password Safe and are not shown again when settings are reopened. **Do not put tokens in the path.** If the private part cannot be saved or read, the plugin reports an error or asks for the full address again; it does not fall back to saving it in plain text or connecting with a truncated URL. The embedded browser loads the full address. The full entry URL is handed to your system browser only when you choose **Open in Browser**. Disconnecting a remote session closes this project's plugin view; it does not stop the server or erase the saved address.

## Chinese input in the embedded browser

The plugin attempts to enable input-method handling for embedded JCEF browsers, but it takes over only when an off-screen browser uses the supported JetBrains input-method listener. Native windowed input and components that cannot be handled safely retain their original behavior. Where the guard applies, Chinese input immediately after an IDE-inserted reference should append the first character after that reference; when draft text is explicitly selected first, input should replace only the selection. Not every IDE, OS, or input method combination has been tested.

## Development and build

Use JDK 21 and the Gradle Wrapper included in this repository. On macOS/Linux:

```sh
sh ./gradlew test buildPlugin
# Run a development IDE with the plugin: sh ./gradlew runIde
```

In Windows PowerShell:

```powershell
.\gradlew.bat test buildPlugin
# Run a development IDE with the plugin: .\gradlew.bat runIde
```

Building and running tests does not establish compatibility with every JetBrains IDE.

## License

This project is released under the [MIT License](LICENSE).
