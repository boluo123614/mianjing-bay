# 第三方声明

源项目技术派及其贡献者的声明见根目录 [License](License) 和 [README](README.md)。

UI 中随上游提供的第三方组件保留了原文件中现有的版权和许可头。可查阅：

- [CodeMirror 原许可](mianjing-bay-ui/src/main/resources/static/editormd/lib/codemirror/LICENSE)
- [KaTeX README 与 MIT 许可说明](mianjing-bay-ui/src/main/resources/static/katex/README.md)
- Editor.md、STOMP、Popper、Marked 等现有静态资源保留其原有声明。

Maven 和小程序包管理器的依赖通过清单声明，未将下载的依赖缓存或编译包纳入此源码副本。重新分发构建产物前，按实际打包的依赖核对许可证和附件。包括 iText、MySQL Connector/J 与 Elasticsearch 客户端，其许可由相应依赖项目确定。


## 公开版界面资源复核

复核了小程序 assets/images/ 和 assets/tabbar/ 下的 28 项，以及 Web static/img/ 下的 18 项。上游提交可证明文件进入项目的时间和路径，但未提供这些具体图像的作者或再分发许可。未将旧站标识或运营图像作为可发布品牌素材沿用。

这 46 项原始文件均从公开副本移出。应用保留原有资源路径，内容为本副本重新绘制的几何图标、背景和站点标识。替代资源不包含上游图像、第三方字体文件或复制的矢量轮廓，在本副本的 Apache-2.0 许可证下提供。logo.svg 使用系统字体，没有随该资源分发字体。

此处理仅涵盖这 46 项待核资源。保留的第三方组件按其自身声明处理，适用的版权头和许可证文件仍随源代码保留。来源声明见 NOTICE。
