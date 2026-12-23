<div align="center">

<img src="https://getrebuild.com/img/logo256.png" alt="REBUILD" width="128" />

## REBUILD

### **AI 驱动的智能业务平台**

[![License GPLv3](https://img.shields.io/github/license/getrebuild/rebuild.svg)](https://getrebuild.com/legal/service-terms)
[![License 商业授权](https://img.shields.io/badge/license-%E5%95%86%E4%B8%9A%E6%8E%88%E6%9D%83-red.svg)](https://getrebuild.com/legal/service-terms)
[![Codacy](https://api.codacy.com/project/badge/Grade/599a0a3e46f84e6bbc29e8fbe4632860)](https://www.codacy.com/app/getrebuild/rebuild)
[![Docker Image Version](https://img.shields.io/docker/v/getrebuild/rebuild?label=Docker%20Image)](https://www.getrebuild.com/learn/install-use-docker)

[在线体验](https://nightly.getrebuild.com/) · [下载安装](https://getrebuild.com/download) · [更新日志](https://getrebuild.com/docs/dev/changelog?v=4.6) · [更多介绍](https://getrebuild.com/learn/declaration)

</div>

## 项目简介

REBUILD 是一款 AI 驱动的智能业务平台。内置 Rex AI，可通过对话创建业务实体、配置流程、生成页面，也可将 AI 生成的页面发布为独立微应用，业务人员直接描述需求即可得到可用的系统。

AI 搭建并非脱离体系的自由生成，而是落在「开放式设计」的底层体系之上，业务实体、字段、布局、审批流程、任务计划与权限规则均可全图形化配置，零代码搭建，所见即所得。AI 生成与人工配置共用同一套数据模型、校验规则和权限体系，由底层统一把关，结果可靠，也可以随时互相补充与调整。

系统支持电脑、手机使用，也可嵌入企业微信、钉钉、飞书，无缝衔接日常工作。经过数年积累与数百家企业用户验证，系统日益稳定。

**核心能力**

| 能力            | 说明                                                       |
| --------------- | ---------------------------------------------------------- |
| Rex AI 多智能体 | 按业务场景创建多个 AI 助手协同工作，支持工具调用与知识库   |
| AI 微应用       | 将 AI 生成的页面发布为独立应用，可开放给指定人员访问       |
| 零代码建模      | 全图形化设计业务实体、字段、布局，所见即所得               |
| 流程自动化      | 触发器、审批流程、任务计划，业务规则随需配置               |
| 精细化权限      | 团队、角色、部门多维度权限控制，AI 能力同样受权限约束      |
| 多端体验        | WEB 端 + 手机版，随时随地处理业务                          |
| 开放集成        | OpenAPI 与 MCP 对接外部系统，支持 Java/SpringBoot 二次开发 |
| 极简部署        | 一个安装包即开即用，支持 Docker 与私有云、本地部署         |

## 功能预览

**快速开始**

![](https://www.qn-cdn2.getrebuild.com/upload/20261215/1797335472951-akey-build.PNG)

**Rex AI**

![](https://www.qn-cdn2.getrebuild.com/upload/20261215/1797335027032-rex-ai.PNG)

**微应用**

![](https://www.qn-cdn2.getrebuild.com/upload/20261215/1797335215499-minapp.PNG)

**手机版**

<img src="https://www.qn-cdn2.getrebuild.com/pub/images/readme/h5-mobile.png" width="360"/>

## 适用场景

| 用户类型     | 典型场景                                                       | 优势                                                            |
| ------------ | -------------------------------------------------------------- | --------------------------------------------------------------- |
| 企业 IT 团队 | 快速搭建 CRM、MES、WMS 等业务系统                              | AI 生成与零代码配置结合，业务实体、权限、流程快速落地           |
| 中小企业     | 缺乏开发资源与预算                                             | 开源免费版满足基础需求，商业版提供多智能体、AI 微应用等高阶能力 |
| 业务管理者   | 销售（客户、商机）、供应链（库存、出入库）、生产（工单、进度） | 直接描述需求，AI 辅助搭建，随需调整                             |
| 系统升级企业 | 替换老旧 OA、Excel 管理                                        | 数据迁移、多实体关联、审计追踪                                  |
| 开发者       | 二次开发与系统集成                                             | OpenAPI、MCP 与 Java/SpringBoot 扩展，灵活自主                  |

## 开始使用

无需配置复杂的运行环境，零依赖快速部署。如只想快速了解，可直接 [在线体验](https://nightly.getrebuild.com/)（默认超级管理员用户名密码为 `admin` / `admin`）。新用户建议先阅读 [快速上手指南](https://getrebuild.com/learn/quick-start) 了解基本概念。

### 1. 使用 Docker

```bash
docker run -d --name rebuild -p 18080:18080 getrebuild/rebuild:latest
```

启动后访问 [http://localhost:18080/](http://localhost:18080/) 开始体验。生产环境建议配合 MySQL 使用，更多详情请参见 [Docker 安装指南](https://getrebuild.com/learn/install-use-docker)。

### 2. 使用已发布版本

首先 [下载](https://getrebuild.com/download) 安装包，我们同时提供 `standalone` 与 `boot` 两种安装包。`standalone` 为集成安装包，`boot` 为 SpringBoot 的 `jar` 包，两种安装包在功能上没有区别，根据你所使用的平台选择合适的安装包。

下载后解压（集成安装包），通过 `start-rebuild.bat` 或 `start-rebuild.sh` 启动，启动后访问 [http://localhost:18080/](http://localhost:18080/) 开始体验。更多详情请参见 [安装文档](https://getrebuild.com/learn/install)。

### 3. 通过源码编译

_注意 !!! 生产环境请使用 `master` 分支，其他分支为开发分支，功能存在不确定性！_

```bash
# 拉取
git clone --depth=1 https://github.com/getrebuild/rebuild.git

# 编译（Windows 使用 .\build.ps1）
./build.sh

# 运行
java -jar target/rebuild.jar
```

> `build.sh` 内部执行 `mvnw clean package -DskipTests`，产物为 `target/rebuild.jar`。需要同时构建手机端时加 `-mob` 参数

运行后打开浏览器输入 [http://localhost:18080/](http://localhost:18080/) 开始体验。

## 开发

REBUILD 支持 `jar` 与 `war` 两种打包/运行模式，两种模式在开发与使用上没有区别。默认情况下使用 SpringBoot `jar` 模式，启动类为 [BootApplication](https://github.com/getrebuild/rebuild/blob/master/src/main/java/com/rebuild/core/BootApplication.java)。

如你希望使用外部 Tomcat（或其他 Java Web 容器）即 `war` 方式，请将 `pom.xml` 文件中注释为 `UNCOMMENT USE TOMCAT` 的下一行取消注释。

### 开发环境

REBUILD 对于开发环境的要求非常简单，由于使用 Java 开发，因此可以运行在几乎所有操作系统上。请按如下清单准备。

| 依赖                      | 说明                              |
| ------------------------- | --------------------------------- |
| JDK 1.8+                  | 必须，兼容 OpenJDK                |
| MySQL 5.6+                | 非必须，自带 H2 数据库            |
| Apache Maven 3.6+         | 非必须，IDE 自带                  |
| Redis 3.2+                | 非必须，默认使用内置 Ehcache 缓存 |
| Tomcat 8.0+               | 非必须，默认使用内置 Tomcat       |
| IDEA 或 Eclipse (for JEE) | 推荐                              |

更多详情请参见 [开发人员文档](https://getrebuild.com/docs/dev/)

## 社区交流

使用中遇到问题或有建议，欢迎提交 [Issue](https://github.com/getrebuild/rebuild/issues) 与我们交流。如果项目对你有帮助，欢迎点个 Star 支持。

> 加入 REBUILD 官方 QQ 交流群 744487038 1013051587 GET 更多使用技能

## 授权 License

REBUILD 使用 GPL-3.0 开源许可和商业授权双重授权协议，使用将被视为你自愿承诺接受 [用户服务协议](https://getrebuild.com/legal/service-terms) 之所有条款。

REBUILD uses the GPL-3.0 open source license and commercial license dual license agreement. Use will be deemed your voluntary commitment to accept all terms of the [Agreement](https://getrebuild.com/legal/service-terms).

## 购买商业授权

如果 REBUILD 对贵公司业务有帮助，请考虑 [购买商业授权](https://getrebuild.com/#pricing-plans) 以支持 REBUILD 可持续发展。除可享有全部功能以外，还可以得到更高级别的技术支持服务。非常感谢！

## V4.6 新特性

**AI 能力**

- **多智能体** 按业务场景创建多个助手，可协作处理复杂问题
- **AI 微应用** AI 生成的页面可发布为独立应用
- **Token 限额** 按日或按月设限，超限自动停用
- **会话体验** 支持公开分享与置顶，敏感操作二次确认
- **工具集** 新增图表、公式、报表、微应用页面等工具

**业务配置**

- **高级计算公式** 支持代码模式，多行编写与语法高亮
- **审批流程** 相同审批人自动通过，转审加签可填批注与附件
- **其他优化** 字段分钟步长、权限按实体复制、应用资源包导入导出

**手机端**

- 新增 Rex AI 悬浮入口与 AI 微应用入口
- 审批批注支持上传附件，优化暗黑主题

更多更新详情请参见 [更新日志](https://getrebuild.com/docs/dev/changelog?v=4.6)
