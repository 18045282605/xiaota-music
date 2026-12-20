# 阿维塔座舱知识库 · `sealed` 表（21 条）

> 来源：`阿维塔座舱知识库.db`（SQLite，原样归档于上层目录）。本文件为可读导出，字段原样保留。


## [1] CarService / CarPropertyManager / dumpsys car_service

- **id**: 1
- **why**: 这台车机根本没有 car_service
- **evidence**: `cmd car_service` 与 `dumpsys car_service` 均报 Can't find service；AOSP 那套属性表在这车上无效


## [2] adb install / pm install / cmd package install（含 --skip-verification）

- **id**: 2
- **why**: installpolicy=4 硬策略，弹窗只有「取消」
- **evidence**: 返回 INSTALL_FAILED_ABORTED；试一次就换 HDB 通道


## [3] adb root / su / remount / setprop 改系统属性

- **id**: 3
- **why**: production builds 拒绝 + SELinux 直接拒
- **evidence**: adbd cannot run as root in production builds；su 不存在


## [4] startActivity 原车车控页（空调/座椅/灯光）

- **id**: 4
- **why**: 全部要求 signature|privileged
- **evidence**: 实测 Permission Denial；部分页面挂 HW_SIGNATURE_OR_SYSTEM，shell 也拉不动


## [5] 车控 ContentProvider（8 个）

- **id**: 5
- **why**: 全部 not exported，UID 10083
- **evidence**: 查询直接 SecurityException


## [6] 4 组 normal 权限 Provider（冰箱/手套箱/驾驶模式/故障原因）

- **id**: 6
- **why**: 写的是本地 Room 库，是 UI 状态缓存，不是车控总线
- **evidence**: 反编译确认；三个 query 直接抛 Not yet implemented；冰箱 cols=2/rows=0


## [7] hosauto SDK（466 个 Manager 类）

- **id**: 7
- **why**: APK 内全是 stub
- **evidence**: 方法体统一 throw RuntimeException("Stub!")；系统侧只有 4 个 service 且 exported 全 false


## [8] 找 hwcarcontrol 的 exported 组件

- **id**: 8
- **why**: 352 个组件，exported 数为 0
- **evidence**: manifest 全量解析


## [9] 座椅加热 / 通风 / 按摩 / 方向盘加热 / 除霜 读信号

- **id**: 9
- **why**: 系统进程自己订阅都失败
- **evidence**: com.huawei.intelligencehap 订阅返回 Failed to send the service request；全工程 grep 零命中


## [10] 车外温度走车机信号

- **id**: 10
- **why**: 无该传感器
- **evidence**: 顶栏温度是网络天气 LiveWeatherProcessor；Vehicle.Cabin.HVAC.AmbientAirTemperature 车内还是车外未确认


## [11] IMU / 加速度 / 陀螺仪 / 磁力计 / 气压 / 光照

- **id**: 11
- **why**: 被系统独占，拿不到
- **evidence**: com.huawei.cvms…IMUManager（uid 1000）独占；第 8 页 9 张传感器卡全部 --，已整页换成胎压


## [12] 增程器运行状态 / 电机功率

- **id**: 12
- **why**: 信号恒异常
- **evidence**: TRANSMISSION_RANGE_EXTENDER_RUNNING_STATUS 永远 exception=Failed to send the service request，真点火后仍 exception


## [13] 油量（升）

- **id**: 13
- **why**: 只有续航 km，没有油箱液位信号
- **evidence**: —


## [14] 能耗 kWh/100km

- **id**: 14
- **why**: 无对应信号
- **evidence**: —


## [15] /proc/stat 读 CPU 负载

- **id**: 15
- **why**: Android 12 限制普通 App 访问
- **evidence**: 读不到，已退化为显示核数


## [16] input tap / swipe 作为产品实现

- **id**: 16
- **why**: App 无 INJECT_EVENTS
- **evidence**: 仅 shell（uid 2000）可用，只能当调试手段；所以控车只能走无障碍


## [17] cmd package set-home-activity 抢默认桌面

- **id**: 17
- **why**: 抢不到
- **evidence**: —


## [18] 直接投副屏（Presentation / startActivity --display 1 / wm size -d 1）

- **id**: 18
- **why**: WM 无法布局这块屏
- **evidence**: `wm size -d 1` = 0x0；切过去 Activity 0.1s 内 onDestroy，30 秒窗口数 0；只能 overlay 硬贴


## [19] 百度 22.2.1.64 任何形式的改包

- **id**: 19
- **why**: Sagittarius v6 加固 + 签名自校验
- **evidence**: 代码加密不可达，只改 XML 也自校验失败；连布局改都走不到


## [20] Filament 渲染车模

- **id**: 20
- **why**: MuMu 与真车均日志正常、画面纯黑
- **evidence**: —


## [21] 华为 SR 取感知画面

- **id**: 21
- **why**: 数据在智驾域私有通道
- **evidence**: 抓屏要系统签名或 MediaProjection（车机禁用）；嵌 Activity 要目标允许多窗口

[End of file.]
