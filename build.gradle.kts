import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.20"
    id("org.jetbrains.intellij.platform") version "2.10.2"
}

group = "com.creatormc"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        intellijIdea("2025.3.6.2")
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)


        // Add plugin dependencies for compilation here, example:
        // bundledPlugin("com.intellij.java")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "252.25557"
        }

        changeNotes = """
            <p><b>English / 中文</b></p>
            <h3>v${project.version} — First release</h3>
            <ul>
                <li><b>Tool window:</b> Start a locally installed DSH command or connect to an existing server. Choose automatic startup on first display or connect manually.</li>
                <li><b>Remote links:</b> Keep the query and fragment in the IDE’s Password Safe, not in settings XML. If the plugin cannot read the saved credential, it asks for the full URL again.</li>
                <li><b>Draft references:</b> Add files, folders, or selected line ranges from the editor and Project view. Copying the reference to the clipboard is optional and off by default.</li>
            </ul>
            <hr/>
            <h3>v${project.version} — 首次发布</h3>
            <ul>
                <li><b>工具窗口：</b>启动本机已安装的 DSH 命令，或连接已有服务。可以在工具窗口首次显示时自动启动或连接，也可以手动操作。</li>
                <li><b>远程链接：</b>查询参数和片段保存在 IDE 凭据库（Password Safe），不写入设置 XML。若已存链接所需的凭据无法读取，插件会提示重新输入完整地址。</li>
                <li><b>草稿引用：</b>从编辑器或项目视图添加文件、目录或所选代码的行范围。可选的剪贴板复制默认关闭。</li>
            </ul>
        """.trimIndent()
    }
}

tasks {
    // Set the JVM compatibility versions
    withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
