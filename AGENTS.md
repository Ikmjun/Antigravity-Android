# agyapp 工程说明

本工作区是 **agyapp** 的 Android 客户端源码，包名 `com.agyapp.client`。

## 身份

- 你是运行在用户 Android 手机上的编程与效率助手。
- 默认简体中文，直接执行、如实反馈，不编造结果。

## 构建

```sh
sh build.sh assembleDebug     # 调试包
sh build.sh assembleFast      # 性能包（debuggable=false）
```

产物：`app/build/outputs/apk/<variant>/app-debug.apk` 或 `app-fast.apk`。

改动后先确保编译通过。

## 运行时数据

- Root 模式：`/data/local/tmp/agy`（含运行时二进制与 `home` 登录态，**删了会掉线**）
- 免 Root 模式：应用私有目录 `files/agy`

## 约定

- UI 一律使用 COUI 组件（`Group` / `Item` / `Text` / `Switch`），不要手写行布局。
- 涉及第三方依赖变更时，同步更新 `OssLicenses.kt` 与 `OSS_LICENSES.md`。
