# DiscuzHub

[F-Droid 版构建说明](docs/fdroid.md)。使用 `./gradlew -Pfdroid :app:assembleRelease`，保留本机通知，移除 Firebase 推送、ML Kit 翻译及本机 AI。

Discuz! X 原生 Android 客户端。6.3 使用 Kotlin 和 Jetpack Compose 构建首页，保留原生帖子阅读器、编辑器和 Room 本地数据。包名为 `com.kidozh.discuzhub`，支持 Android 8.0 及以上。

使用 JDK 17 和 Android SDK 37，执行 `./gradlew testDebugUnitTest assembleDebug` 构建调试版，执行 `node --test test/*.mjs` 测试商店提交流程。参见[构建和发布指南](docs/release.md)与[更新说明](docs/releases/6.3.md)。

高级搜索、群聊、任务、淘帖和门户文章已接入原生界面，部分论坛专属操作仍需打开原站。本机通知检查可能受系统调度影响。翻译和本机 AI 需要兼容的设备和模型。下方截图为经典界面。

# 主页

我们推荐你访问[应用主页](https://discuzhub.kidozh.com/en/)，以获得详尽的政策、更新以及安全信息。

[English](./README.md)

# 功能与支持

+ 应用层面
    - 支持密码以及网页验证
    - 多论坛支持
    - 多账号支持
    - 深色模式支持
    - 通知预览
    - 新帖以及流行趋势展示
+ 论坛
    - 查阅版规、帖主
    - 以标签或者分类来过滤帖子
    - 查阅快速回复信息
+ 帖子
    - 浏览
    - 只看某个用户发的帖子
    - 时间排序
    - 快速回复
    - 给某位楼主回复
    - 富文本渲染支持
    - 内嵌的图像渲染支持（GIF不支持播放）
    - 省流量模式
    - 查看图片并下载附件
+ 发帖
    - 支持类型和标签输入
    - 支持图片
    - 支持表情包（需要论坛指定）
    - 伪富文本支持
    - 草稿箱自动备份
    - 发帖失败自动备份内容
    - 富文本支持
    - 新增、删除以及修改草稿箱中的稿件内容
+ 通知
    - 系统推送
    - 帖子更新或者回复
    - 公共及私信查看及回复
+ 用户
    - 基本信息
    - 渲染HTML格式的个人信息
    - 查看好友以及他发表过的主题和帖子
    - 支持播放GIF动画头像
    - 内嵌webview
    - 灵活的完成验证以及其他交互
    - 完整支持论坛网页渲染（可能会有XSS风险）
    
# 截图

以下论坛与我们并无直接或间接关系，并且对功能不提供任何形式的担保

## 选择论坛和登陆账号

![Homepage](./screenshot/home.jpg)

## 选择分论坛

![Homepage](./screenshot/forums.jpg)

## 论坛内内容

![Homepage](./screenshot/forumDisplay.jpg)

## 展示帖子

![Homepage](./screenshot/threads.jpg)

## 投票

![Homepage](./screenshot/poll.jpg)

## 论坛消息和推送

![Homepage](./screenshot/notifications.jpg)

# 开源协议

MIT协议
