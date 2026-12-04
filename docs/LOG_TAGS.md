# 日志 TAG 索引（自动生成，勿手改）

本文件由 `node scripts/gen_log_tags.cjs` 生成；新增/修改 `[Hchat:*]` 日志前缀后运行脚本更新，CI 用 `--check` 校验。

共 93 个 TAG。按 TAG 可定位到对应功能源码，再配合 `docs/DEBUGGING.md` 的排查路径。

| TAG | 文件数 | 主要文件 |
| --- | ---: | --- |
| `Hchat:AntiRecall` | 1 | app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallFeature.kt |
| `Hchat:AutoMessageForward` | 2 | app/src/main/java/h/Hchat/hooks/items/automessageforward/AutoMessageForwardFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/automessageforward/AutoMessageForwardRuntime.kt |
| `Hchat:AutoOriginalImage` | 1 | app/src/main/java/h/Hchat/hooks/items/autooriginal/AutoOriginalImageFeature.kt |
| `Hchat:AutoReply` | 11 | app/src/main/java/h/Hchat/hooks/items/autoreply/AutoReplyAiConversation.kt<br>app/src/main/java/h/Hchat/hooks/items/autoreply/AutoReplyDispatcher.kt<br>app/src/main/java/h/Hchat/hooks/items/autoreply/AutoReplyFeature.kt … |
| `Hchat:AutoTransfer` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/transfer/AutoTransferFeature.kt |
| `Hchat:BlockAtAllNotification` | 1 | app/src/main/java/h/Hchat/hooks/items/atallnotify/AtAllNotificationBlockFeature.kt |
| `Hchat:CallMediaLimit` | 1 | app/src/main/java/h/Hchat/hooks/items/callmedialimit/CallMediaLimitFeature.kt |
| `Hchat:ChatTimeStyle` | 1 | app/src/main/java/h/Hchat/hooks/items/chattime/ChatTimeStyleFeature.kt |
| `Hchat:ChatToolbar` | 1 | app/src/main/java/h/Hchat/hooks/items/chattoolbar/ChatToolbarRuntime.kt |
| `Hchat:codex` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/CodexSettings.kt |
| `Hchat:CodexUpdater` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/CodexUpdater.kt |
| `Hchat:CodexWeb` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/CodexWebServer.kt |
| `Hchat:CodexWebGuard` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/CodexWebGuard.kt |
| `Hchat:CodexWebUpdater` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/CodexWebUpdater.kt |
| `Hchat:ConfigStore` | 1 | app/src/main/java/h/Hchat/preferences/ConfigStore.kt |
| `Hchat:ConversationGroup` | 24 | app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupClickBridge.kt<br>app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupDocumentBridge.kt<br>app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupFeature.kt … |
| `Hchat:ConversationGroupHome` | 1 | app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupHomeProjection.kt |
| `Hchat:ConversationMenuExtension` | 1 | app/src/main/java/h/Hchat/hooks/core/ConversationMenuExtensionRegistry.kt |
| `Hchat:ConversationTabs` | 4 | app/src/main/java/h/Hchat/hooks/items/conversationtabs/ConversationTabsIconPicker.kt<br>app/src/main/java/h/Hchat/hooks/items/conversationtabs/ConversationTabsIconStore.kt<br>app/src/main/java/h/Hchat/hooks/items/conversationtabs/ConversationTabsRuntime.kt … |
| `Hchat:Crash` | 1 | app/src/main/java/h/Hchat/crash/CrashReportRuntime.kt |
| `Hchat:CustomAvatar` | 1 | app/src/main/java/h/Hchat/hooks/items/customfriendavatar/CustomFriendAvatarFeature.kt |
| `Hchat:CustomFriendAvatar` | 1 | app/src/main/java/h/Hchat/hooks/items/customfriendavatar/CustomFriendAvatarStore.kt |
| `Hchat:CustomNotification` | 2 | app/src/main/java/h/Hchat/hooks/items/customnotify/CustomNotificationFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/customnotify/CustomNotificationRuntime.kt |
| `Hchat:DBDiag` | 1 | app/src/main/java/h/Hchat/hooks/api/runtime/WeChatDatabaseListenerApi.java |
| `Hchat:DexBridgeHolder` | 1 | app/src/main/java/h/Hchat/dexkit/DexBridgeHolder.java |
| `Hchat:DexFinder` | 6 | app/src/main/java/h/Hchat/dexkit/DexCacheGroups.java<br>app/src/main/java/h/Hchat/dexkit/DexCacheSerializer.java<br>app/src/main/java/h/Hchat/dexkit/DexFinder.java … |
| `Hchat:DexInstall` | 1 | app/src/main/java/h/Hchat/hooks/core/DexInstallScheduler.kt |
| `Hchat:DexKit` | 1 | app/src/main/java/h/Hchat/dexkit/locators/DexLocate.kt |
| `Hchat:Entry` | 1 | app/src/main/java/h/Hchat/ModuleEntry.java |
| `Hchat:EventBus` | 1 | app/src/main/java/h/Hchat/event/EventBus.java |
| `Hchat:FakeLocation` | 2 | app/src/main/java/h/Hchat/hooks/items/fakelocation/FakeLocationFeature.kt<br>app/src/main/java/h/Hchat/ui/miuix/PickerBridgeSupport.kt |
| `Hchat:FakeMiniProgramHostVersion` | 1 | app/src/main/java/h/Hchat/hooks/items/miniprogrambaselib/FakeMiniProgramBaseLibFeature.kt |
| `Hchat:FakeScanCamera` | 1 | app/src/main/java/h/Hchat/hooks/items/fakescancamera/FakeScanCameraFeature.kt |
| `Hchat:FakeWalletBalance` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/fakebalance/FakeWalletBalanceFeature.kt |
| `Hchat:FeatureManager` | 1 | app/src/main/java/h/Hchat/hooks/core/FeatureManager.kt |
| `Hchat:FinderDetail` | 1 | app/src/main/java/h/Hchat/hooks/items/shortvideo/FinderFeedDetailResolver.kt |
| `Hchat:FinderDownload` | 1 | app/src/main/java/h/Hchat/hooks/items/shortvideo/FinderMediaDownloadSupport.kt |
| `Hchat:FloatingShortcut` | 2 | app/src/main/java/h/Hchat/hooks/items/floatingshortcut/FloatingShortcutIconLoader.kt<br>app/src/main/java/h/Hchat/hooks/items/floatingshortcut/FloatingShortcutRuntime.kt |
| `Hchat:HchatExtra` | 2 | app/src/main/java/h/Hchat/hooks/items/hchatextra/HchatExtraFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/hchatextra/MessageDetailsBindingDiagnostics.kt |
| `Hchat:HideChatAvatar` | 1 | app/src/main/java/h/Hchat/hooks/items/hideavatar/HideChatAvatarFeature.kt |
| `Hchat:HideChatMenu` | 1 | app/src/main/java/h/Hchat/hooks/items/hidemenu/HideChatMenuFeature.kt |
| `Hchat:HomeTextColor` | 1 | app/src/main/java/h/Hchat/hooks/items/hometextcolor/HomeTextColorFeature.kt |
| `Hchat:Hook` | 2 | app/src/main/java/h/Hchat/hooks/core/HookApi.kt<br>app/src/main/java/h/Hchat/hooks/core/HookRegistry.kt |
| `Hchat:HotUpdate` | 1 | app/src/main/java/h/Hchat/hooks/items/hotupdate/DisableHotUpdateFeature.kt |
| `Hchat:KeepAlive` | 1 | app/src/main/java/h/Hchat/hooks/items/keepalive/WeChatKeepAliveRuntime.kt |
| `Hchat:KeepAliveService` | 1 | app/src/main/java/h/Hchat/hooks/items/keepalive/WeChatKeepAliveService.kt |
| `Hchat:KeywordNotification` | 2 | app/src/main/java/h/Hchat/hooks/items/keywordnotify/KeywordNotificationFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/keywordnotify/KeywordNotificationRuntime.kt |
| `Hchat:LinkParse` | 2 | app/src/main/java/h/Hchat/hooks/items/linkparse/LinkParseRuntime.kt<br>app/src/main/java/h/Hchat/hooks/items/linkparse/WorkVideoClient.kt |
| `Hchat:LocalMessage` | 1 | app/src/main/java/h/Hchat/hooks/api/message/WeChatLocalMessageApi.kt |
| `Hchat:MediaDownloader` | 1 | app/src/main/java/h/Hchat/utils/HchatMediaDownloader.kt |
| `Hchat:MessageBlock` | 1 | app/src/main/java/h/Hchat/hooks/items/messageblock/MessageBlockFeature.kt |
| `Hchat:MessageBubble` | 2 | app/src/main/java/h/Hchat/hooks/items/messagebubble/MessageBubbleFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/messagebubble/MessageBubbleStore.kt |
| `Hchat:MessageTextColor` | 1 | app/src/main/java/h/Hchat/hooks/items/messagetextcolor/MessageTextColorFeature.kt |
| `Hchat:MiniProgramSplashAds` | 1 | app/src/main/java/h/Hchat/hooks/items/miniprogramsplashad/SkipGlobalMiniProgramSplashAdsFeature.kt |
| `Hchat:MiniProgramVideoAds` | 1 | app/src/main/java/h/Hchat/hooks/items/miniprogramvideoad/SkipMiniProgramVideoAdsFeature.kt |
| `Hchat:MiuixSettings` | 1 | app/src/main/java/h/Hchat/ui/miuix/MiuixSettingsPage.kt |
| `Hchat:MomentsAds` | 1 | app/src/main/java/h/Hchat/hooks/items/moments/RemoveMomentsAdsFeature.kt |
| `Hchat:NativeLoader` | 1 | app/src/main/java/h/Hchat/loader/utils/NativeLibraryLoader.java |
| `Hchat:NetQueue` | 1 | app/src/main/java/h/Hchat/hooks/api/net/WeChatNetworkDispatcher.java |
| `Hchat:OriginalMomentsUpload` | 1 | app/src/main/java/h/Hchat/hooks/items/moments/OriginalMomentsUploadFeature.kt |
| `Hchat:PluginMarket` | 2 | app/src/main/java/h/Hchat/hooks/items/script/market/PluginMarketClient.kt<br>app/src/main/java/h/Hchat/hooks/items/script/market/PluginMarketInstaller.kt |
| `Hchat:ProfileId` | 1 | app/src/main/java/h/Hchat/hooks/items/profileid/ProfileIdFeature.kt |
| `Hchat:Proot` | 1 | app/src/main/java/h/Hchat/hooks/items/script/agent/ProotEnvironment.kt |
| `Hchat:Protobuf` | 4 | app/src/main/java/h/Hchat/hooks/items/protobuf/ProtobufGenericSender.java<br>app/src/main/java/h/Hchat/hooks/items/protobuf/ProtobufPacketFileLogger.kt<br>app/src/main/java/h/Hchat/hooks/items/protobuf/ProtobufPacketHook.java … |
| `Hchat:QQMusicOrder` | 1 | app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicOrderFeature.kt |
| `Hchat:QuickRead` | 1 | app/src/main/java/h/Hchat/hooks/items/quickread/QuickMarkReadRuntime.kt |
| `Hchat:RedPacket` | 2 | app/src/main/java/h/Hchat/hooks/items/payment/core/RedPacketLogger.java<br>app/src/main/java/h/Hchat/hooks/items/payment/grab/RedPacketSilentHandler.java |
| `Hchat:RedPacketAnnouncer` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/notify/RedPacketAnnouncer.java |
| `Hchat:RedPacketNotifier` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/notify/RedPacketNotifier.java |
| `Hchat:RedPacketReply` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/reply/RedPacketAutoReply.java |
| `Hchat:RedPacketWish` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/reply/RedPacketWishSender.java |
| `Hchat:RoundAvatar` | 1 | app/src/main/java/h/Hchat/hooks/items/roundavatar/RoundAvatarFeature.kt |
| `Hchat:Script` | 13 | app/src/main/java/h/Hchat/hooks/items/script/ScriptAsyncScope.kt<br>app/src/main/java/h/Hchat/hooks/items/script/ScriptDelayScope.kt<br>app/src/main/java/h/Hchat/hooks/items/script/ScriptDexKitBridge.kt … |
| `Hchat:ScriptAgent` | 6 | app/src/main/java/h/Hchat/hooks/items/script/agent/ScriptPluginAgentClientSupport.kt<br>app/src/main/java/h/Hchat/hooks/items/script/agent/ScriptPluginAgentDiagnostics.kt<br>app/src/main/java/h/Hchat/hooks/items/script/agent/ScriptPluginAgentSessionStore.kt … |
| `Hchat:ScriptAgentSkills` | 1 | app/src/main/java/h/Hchat/ui/miuix/ScriptPluginAgentSkillsPage.kt |
| `Hchat:ScriptManager` | 2 | app/src/main/java/h/Hchat/hooks/items/script/ScriptPluginManager.kt<br>app/src/main/java/h/Hchat/ui/miuix/ScriptPluginDialogsMiuix.kt |
| `Hchat:ScriptPlugin` | 1 | app/src/main/java/h/Hchat/hooks/items/script/ScriptPluginCatalog.kt |
| `Hchat:Settings` | 2 | app/src/main/java/h/Hchat/hooks/items/settings/SettingsFeature.kt<br>app/src/main/java/h/Hchat/ui/miuix/MainSettingsPageMiuix.kt |
| `Hchat:SettingsDex` | 1 | app/src/main/java/h/Hchat/dexkit/SettingsDexFinder.java |
| `Hchat:SettingsInjector` | 1 | app/src/main/java/h/Hchat/hooks/api/ui/SettingsInjector.java |
| `Hchat:SnsAntiRecall` | 1 | app/src/main/java/h/Hchat/hooks/items/moments/SnsAntiRecallFeature.kt |
| `Hchat:StatusTextLimit` | 1 | app/src/main/java/h/Hchat/hooks/items/statuslimit/StatusTextLimitFeature.kt |
| `Hchat:Storage` | 1 | app/src/main/java/h/Hchat/preferences/HchatStorage.kt |
| `Hchat:Tablet` | 1 | app/src/main/java/h/Hchat/hooks/items/tablet/WeChatTabletFeature.kt |
| `Hchat:Term` | 3 | app/src/main/java/h/Hchat/hooks/items/script/agent/ProotTerminalView.kt<br>app/src/main/java/h/Hchat/hooks/items/script/agent/TerminalFonts.kt<br>app/src/main/java/h/Hchat/hooks/items/script/agent/TermuxSessions.kt |
| `Hchat:TermsGate` | 1 | app/src/main/java/h/Hchat/preferences/TermsGate.kt |
| `Hchat:TextDecorator` | 1 | app/src/main/java/h/Hchat/hooks/api/message/OutgoingTextDecoratorRegistry.kt |
| `Hchat:TextSpeech` | 2 | app/src/main/java/h/Hchat/hooks/items/textspeech/TextSpeechFeature.kt<br>app/src/main/java/h/Hchat/hooks/items/textspeech/TextSpeechRuntime.kt |
| `Hchat:TransferNotifier` | 1 | app/src/main/java/h/Hchat/hooks/items/payment/transfer/TransferSuccessFeedback.kt |
| `Hchat:VoiceCountdown` | 1 | app/src/main/java/h/Hchat/hooks/items/voicecountdown/VoiceCountdownRuntime.kt |
| `Hchat:WechatApi` | 2 | app/src/main/java/h/Hchat/ModuleEntry.java<br>app/src/main/java/h/Hchat/hooks/api/core/WechatApiFeature.java |
| `Hchat:WindowsOnline` | 1 | app/src/main/java/h/Hchat/hooks/items/windowsonline/HideWindowsOnlineFeature.kt |
| `Hchat:XiaozhiConsole` | 1 | app/src/main/java/h/Hchat/hooks/items/autoreply/XiaozhiConsoleApi.kt |
