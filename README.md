# fcmfix · Android 17 适配版

[![Android CI](https://github.com/SuzukiNatsume/fcmfix/actions/workflows/android.yml/badge.svg)](https://github.com/SuzukiNatsume/fcmfix/actions/workflows/android.yml)

本分支针对 **Android 17（API 37）** 的广播投递流程做了适配，让未运行的应用在收到 FCM/GCM 推送时有机会被唤醒并显示通知。设置界面参照 HyperOS 4 的应用管理页，支持浅色和深色模式。

## 使用方法

1. 在 LSPosed 中启用 fcmfix，勾选「系统框架」，按管理器提示重启。MIUI / HyperOS 上如果推送正常，可以不勾选「电量和性能」。
2. 打开 fcmfix，按系统提示允许读取应用列表。如果只显示 fcmfix，请检查权限后重新打开。
3. 在「允许唤醒的应用」中点按整行或右侧开关，长按可查看包名。应用选择和通知设置通过 LSPosed 保存。
4. 如需检查 Google Play 服务的推送连接，点按「FCM 诊断」。

列表优先显示已选应用，其次是检测到相关接收器的应用。**FCM** 标记仅供筛选，不能确认应用已成功注册推送。「全选包含 FCM 的应用」会保留之前选中的其他应用。

## 隐藏和恢复桌面图标

先确认能从 **LSPosed → 模块 → fcmfix → 模块设置** 打开本页，再开启「隐藏桌面图标」。隐藏后仍可通过同一路径进入，关闭开关即可恢复图标。桌面启动器可能需要几秒钟刷新。

## 验证范围

已在 Android 17（API 37）/ HyperOS 4 真机检查应用列表、桌面图标隐藏与恢复，以及通过 LSPosed 模块设置 Intent 启动。此次界面测试未验证实际推送唤醒。

## 附加功能

- 阻止Android系统在应用停止时自动移除通知栏的通知
- 在miui/hyperos(?)/OxygenOS15(?)/ColorOS15(?)上动态解除来自fcm的自启动限制
- 移除miui/hyperos对后台应用的通知限制
- 没有预期唤醒目标应用时发送提示通知

## 关于 FCM

fcm是在Android中由google维护的一条介于google服务器与gms应用之间用于推送通知的长链接。  
一般的工作流程为应用服务器将消息发送到google服务器，google服务器将消息推送给gms应用，gms应用通过广播传递给应用，应用通过接收到的fcm消息决定是否发送通知和通知内容。  
其中gms通过fcm广播通知应用时，如果应用处于非运行状态，就会出现`Failed to broadcast to stopped app`，fcmfix主要就是解决这个问题。

## 已知问题

- 非miui/hyperos/OxygenOS15/ColorOS15系统可能需要给予目标应用类似允许自启动的权限，以及电池选项设置为不优化。
