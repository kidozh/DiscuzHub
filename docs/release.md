# Discuz Hub Android 发布

本仓库独立维护原生 Android 应用 `com.kidozh.discuzhub`。正式包沿用 5.5 APK 的签名证书。调试包使用 `.debug` 后缀。不要把其他应用的签名文件、服务账号或产物放进本仓库。

## 构建和验收

使用 JDK 17、Android SDK 37 和 Node.js 24。运行以下检查。

```sh
python3 scripts/release.py
node --test test/*.mjs
./gradlew testDebugUnitTest assembleDebug assembleRelease bundleRelease
./gradlew connectedDebugAndroidTest
```

最后一项在测试设备上验证论坛、账号、草稿和历史表的旧版本迁移。迁移测试只使用独立的临时数据库。另一个设备测试用本地测试站点模拟下载失败和重试，核对文件读取及账号隔离。编辑器测试用本地站点检查回帖、引用、附件和语音入口，另用临时数据库核对录音恢复、账号隔离和清空范围。GitHub 的 Android 工作流会在签名前创建 API 35 模拟器运行这些测试。还应在测试设备安装上一个正式 APK，添加测试论坛，再用 `adb install -r DiscuzHub.apk` 覆盖安装，核对原有数据。

## GitHub Release

1. 在 `app/build.gradle` 更新版本名和递增的版本号，确认 Google Play 中没有使用过这个版本号。在 `docs/releases/<版本名>.md` 填写本次 Android 变化，首行为 `# Discuz Hub 6.3 (54)` 这样的标题，正文不超过 500 字。
2. 推送 master 后检查 Android 工作流。签名只使用 DiscuzHub 的 `SIGNING_KEY`、`KEY_STORE_PASSWORD`、`ALIAS` 和 `KEY_PASSWORD`。CI 检查包名、版本、APK 签名和 AAB 签名。
3. 推送格式为 `v6.3+54` 的标签。CI 创建 GitHub Release 草稿，附 APK、AAB、SHA256SUMS 和 release.json。核对草稿的更新说明、校验值和覆盖安装结果。
4. 发布正式 Release 后，Play 作业校验附件与标签，使用同一份 AAB 提交 production 并回查审核状态。草稿和预发布不会提交。另有未完成的正式版时，脚本会停止，以免覆盖。

## Google Play 一次性配置

在有权管理原生项目 `discuz-hub` 的账号下执行 `gcloud auth login` 和 `scripts/setup_play_identity.sh`。脚本为 Discuz Hub 创建专用服务账号和 GitHub OIDC 信任，只允许本仓库指定工作流的版本标签发布事件。无需下载私钥。

将脚本输出的两个值写入 [DiscuzHub 的 Actions 变量](https://github.com/kidozh/DiscuzHub/settings/variables/actions)。在 [Play Console](https://play.google.com/console/) 的用户和权限中，为该服务账号单独授权 `com.kidozh.discuzhub` 的应用信息查看权限和正式版发布权限。首次接入时核对上传证书是否与当前 AAB 一致。

若发布时身份尚未配置，完成授权后在该 Release 触发的 Android 工作流中重新运行失败的 play 作业。不要重建标签。只有生产轨道显示正在审核、已获批准待发布或已发布，才可确认已完成送审。


## 手动验收发帖

用测试论坛账号新建普通主题、投票和引用回复。在允许 M4A 的版块分别测试拒绝和授予麦克风权限，录音后试听、保存并重开草稿。语音测试需要带麦克风的设备。检查取消录音不会上传文件，发送失败可以继续编辑，发送成功后回复草稿已清除。在不开放 M4A 的版块检查录音入口隐藏。为投票选择本机图片后保存，重开并核对选项顺序。发布前变更版块投票上限，确认超限时不会发送。
