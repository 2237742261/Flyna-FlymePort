<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_mark.png" width="112" alt="Flyna 图标" />
</p>

<h1 align="center">Flyna</h1>

> **本仓库说明（Fork）**
>
> 这是 [Mangi-11/Flyna](https://github.com/Mangi-11/Flyna) 的移植分支，把 `FlymeFreeform`（Flyme 小窗）的部分交互搬进 Flyna，原作者版权与 GPL-3.0 许可保持不变。
>
> 主要改动：
> - 呼出轮盘去掉旋转/回弹抖动；几何改用 Flyme 基准（外圈 262dp、图标 50dp、内圈半径、选中放大 9%/12%）
> - 新增内圈轮盘（最多 5 个，与外圈互锁）；图标命中改为手指落在图标圆内
> - 深色「更多」按钮改为灰色整圈描边；更多面板支持 50–100% 缩放，按呼出侧贴左/贴右
> - 更多面板：工具前四固定、最近应用按使用统计取 12 个、键盘不再顶起面板、回桌面或上滑手势自动收起
> - 新增：长按迷你窗静音、贴边挂机、临时常亮气泡（点按后固定 15 分钟，息屏即解除）
> - 小窗关闭方式新增「轻击横条」，并用「小窗关闭方式」替换原「点击小窗外关闭」
> - 首页快捷项外圈/内圈分两排、同尺寸铺满；诊断日志开关
>
> 构建：`./gradlew assembleRelease`（本地配置 `sdk.dir`，release 使用本地调试证书签名，`proguard-rules.pro` 保留 `ModuleMain` 入口）。
> 注意：本分支产物与官方包签名不同，不能直接覆盖官方安装；模块每次改动都要递增 `versionCode`，否则 LSPosed 会沿用缓存的旧 dex。

<p align="center">
  <img src="https://img.shields.io/badge/ROM-ColorOS-00A862" alt="面向 ColorOS" />
  <img src="https://img.shields.io/badge/minSdk-35-3DDC84?logo=android" alt="最低 API 35" />
  <img src="https://img.shields.io/badge/libxposed-API_102-4285F4" alt="libxposed API 102" />
</p>

魅族 Flyme 的小窗，将“呼之即来，挥之即去”做得轻巧又顺手。几次简单的滑动与轻点，便能处理眼前的小事，这份细腻的巧思让人愉悦。

当前项目通过 Xposed 模块把这份即用即走的快捷交互带到 ColorOS。

## 预览

<p align="center">
  <img src="docs/images/preview.gif" width="360" alt="Flyna 交互预览" />
</p>

## 功能

- **快速唤出**：从屏幕左右下角向内或向上滑动，呼出扇形菜单，松手即可用小窗打开应用。
- **更多面板**：点击扇形里的“更多”，可打开全部工具与应用面板，并包含“最近”使用列表。
- **快捷项管理**：最多固定 6 个应用、分身、侧边栏工具或快捷方式，支持拖动排序。
- **窗外关闭**：支持单击或双击小窗外区域关闭小窗，也可关闭该功能。
- **上滑迷你窗**：快速上滑普通小窗底部横条，直接切为迷你窗。
- **触发区调节**：左右下角可独立开关，支持调节触发弧长与弧宽，拖动滑块时实时预览范围。
- **自动暂停**：默认在横屏和游戏模式下自动暂停，退出后自动恢复，均支持单独开关。

*更多功能持续开发中。*

## 设计与实现

本项目借鉴 Flyme 的快捷交互，复刻扇形菜单的滑选体验；“更多”窗口复用 ColorOS 智能侧边栏的“全部”面板并补充“最近”分区，应用小窗仍交由系统自由窗能力启动与管理。

完整照搬另一套系统的界面，容易造成视觉与操作上的割裂；另建一套小窗能力，也会增加系统适配与后续维护的成本。因此，我们保留 Flyme 的交互巧思，同时沿用 ColorOS 的界面与窗口能力，让这份体验自然融入当前系统。

## 致谢

- [Flyme](https://www.flyme.com/)：感谢其小窗细腻的设计与交互巧思。
- [libxposed API](https://github.com/libxposed/api)：现代 Xposed API。
- [Miuix](https://github.com/compose-miuix-ui/miuix)：UI 组件库。

## 许可证

本项目基于 GPL-3.0 开源，详情请参阅 [LICENSE](LICENSE)。
