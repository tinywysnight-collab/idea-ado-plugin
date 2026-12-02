# ADO Pipeline Templates for IntelliJ IDEA

在 Settings → Plugins → ⚙ → Install Plugin from Disk 中选择对应的 ZIP，并按 IDEA 提示重启。依赖 IDEA 自带的 YAML 插件。

| IDEA 版本 | 安装包 | 验证情况 |
| --- | --- | --- |
| 2026.1.2（IU-261.24374.151） | `dist/ado-pipeline-templates-1.0.1-idea-2026.1.zip` | 已核对版本范围，编辑功能已在 263 平台回归。尚未在 261 平台运行验证。 |
| 2026.3.0.1 | `dist/ado-pipeline-templates-1.0.0.zip` | 已在本机 build 263.7307.353 平台核心和 YAML 解析器下验证。 |

## 日常编辑

| 场景 | 操作 |
| --- | --- |
| 阅读条件和循环 | 编辑器区分 `${{ }}`、`$[ ]`、`$(name)`、函数、参数、字符串，以及 `if / elseif / else / each / in / insert`。会提示未闭合的表达式和同层缺少前置分支的 `else / elseif`。 |
| 跳转模板或脚本 | 在 `template:` 路径上按 ⌘B 或 ⌘点击，可跟进 steps、jobs、stages、variables 和 extends 的模板。支持任务 `inputs` 中的 `filePath`、`scriptPath`、`Dockerfile` 等文件字段。 |
| 理解参数 | 悬停在模板路径上查看参数、类型和默认值。在调用处对参数名按 ⌘B 可跳到声明。在表达式中可跳转当前文件顶层定义的 `parameters.name`、`variables.name` 和宏变量。 |
| 补全 | 使用 IDEA 的 Basic Completion。支持模板与文件路径、调用参数名、声明的可选值、布尔参数值、当前文件参数与顶层变量、函数、常用任务名及参数类型。 |
| 排查参数 | 能提示静态引用指向的模板不存在、参数名拼错、漏传必填参数，以及字符串不在模板声明的 `values` 中。含条件插入或动态值的调用会跳过不能确定的检查。 |
| 查看上下游 | 编辑器右键或 Find Action 搜索 `ADO: Show Template Dependencies`。展开树，双击或按 Enter 打开文件。树会标记循环、缺失文件和本地无法解析的引用。用 `ADO: Find Template Callers` 在项目中反查直接调用点，结果可在 Usages 窗口逐项打开。 |

Live Templates 默认输入缩写后按 Tab，可在 Settings → Editor → Live Templates 中调整。缩写包括 `adoif`、`adoelseif`、`adoelse`、`adoeach`、`adotemplate`、`adoextends`、`adoparam`、`adosteps`、`adojob`、`adostage`、`adorepo`、`adotask`。在空的 YAML 文件中输入 `adosteps` 可以开始编写模板。

## 路径与外部仓库

无前缀的模板路径相对于引用它的文件，`/ci/build.yml` 从 Git 仓库根目录解析。普通任务文件输入按单仓库默认检出目录解析，也支持 `$(Build.SourcesDirectory)/` 和 `$(System.DefaultWorkingDirectory)/` 前缀。自定义 checkout 目录、运行时生成的路径、通配符和动态表达式需在流水线环境中确认。

若引用 `/templates/build.yml@shared`，先检出对应仓库，在调用方仓库根目录放置 `.ado-template-repos.properties`，例如：

```properties
shared=../ado-shared-templates
```

别名路径可用相对或绝对目录，建议检出与流水线 `resources.repositories[].ref` 相同的版本。在外部模板仓库中，可增加 `self=../application-repo` 以指定 `@self` 对应的消费方。省略该项时，编辑器按当前仓库解析 `@self`。

## 服务端展开预览

打开入口流水线 YAML，运行 **ADO: Preview Expanded YAML on Azure DevOps**。填写 Azure DevOps Services 的组织、项目、pipeline ID 和有权预览该流水线的 PAT。可指定分支和 JSON 格式的模板参数。点击 **Send YAML for Preview** 后，插件才会把当前编辑器中的入口 YAML 提交给 `dev.azure.com` 的 Preview API。成功时在只读标签页打开最终 YAML。

预览依赖已存在的流水线定义。远端读取所选分支的子模板，本地子模板的未提交编辑仅供本地分析。PAT 仅用于本次请求。组织、项目、流水线 ID 和分支保存在 IDEA 项目设置里。网络和认证只用于上述显式预览操作。

## 构建与验证

```sh
python3 build.py
python3 tests/smoke.py
```

默认使用本机 macOS 的 IntelliJ IDEA 安装目录，其他路径可设置 `IDEA_HOME`。构建使用本机 SDK 和 javac，无需下载依赖。测试从发行 ZIP 中读取插件 JAR，用 IDEA 平台核心和随附的 YAML 解析器验证编辑行为、路径、条件、诊断、依赖树及预览协议。图形安装与真实 Azure DevOps 账号的在线预览需要在相应环境中验证。

功能参考 [ADO Pipeline Navigator](https://marketplace.visualstudio.com/items?itemName=RenyPaul.ado-pipeline-navigator)、[Azure Templates Navigator](https://marketplace.visualstudio.com/items?itemName=bogdanbujor.azure-templates-navigator) 和 [Azure YAML Pipelines](https://marketplace.visualstudio.com/items?itemName=CristiParaschiv.azure-yaml-pipelines)。Azure DevOps 的模板与预览行为见 [Microsoft Learn 模板文档](https://learn.microsoft.com/azure/devops/pipelines/process/templates)及 [Preview API](https://learn.microsoft.com/rest/api/azure/devops/pipelines/preview/preview?view=azure-devops-rest-7.1)。
