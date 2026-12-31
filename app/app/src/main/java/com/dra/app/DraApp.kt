package com.dra.app

import android.app.Application
import android.content.Context
import com.dra.app.data.local.AgentSpaceStore
import com.dra.app.data.local.AvatarProfileStore
import com.dra.app.data.local.CrashGuard
import com.dra.app.data.local.SessionStore
import com.dra.app.harness.AgentHarness
import com.dra.app.harness.AutomationScheduler
import com.dra.app.harness.DruleProactiveScheduler
import com.dra.app.harness.DruleStore
import com.dra.app.harness.BudgetLedgerStore
import com.dra.app.harness.ByokStore
import com.dra.app.harness.DynamicIslandBridge
import com.dra.app.harness.EngineFs
import com.dra.app.harness.EngineNet
import com.dra.app.harness.EngineRuntimes
import com.dra.app.vm.prewarmAllSignedInBackends
import com.dra.app.harness.GlobalKernelConfig
import com.dra.app.harness.HeadlessWebBridge
import com.dra.app.harness.KernelTaskStore
import com.dra.app.harness.LinuxContainerEngine
import com.dra.app.harness.LlmGateway
import com.dra.app.harness.McpManager
import com.dra.app.harness.MemoryStore
import com.dra.app.harness.OfflineAsrEngine
import com.dra.app.harness.OfficialBackendEngine
import com.dra.app.harness.PhoneControlEngine
import com.dra.app.harness.PhoneUseConfigStore
import com.dra.app.harness.PhoneUseEngine
import com.dra.app.harness.PhoneUseVirtualDisplayEngine
import com.dra.app.harness.PhoneHttp
import com.dra.app.harness.PhoneProxyConfig
import com.dra.app.harness.PluginMarket
import com.dra.app.harness.SkillSdkEngine
import com.dra.app.harness.SkillStore
import com.dra.app.harness.SubagentTemplateStore
import com.dra.app.harness.TurnCheckpointStore
import com.dra.app.harness.TurnsLedger
import com.dra.app.harness.VideoFrameEngine
import com.dra.app.harness.VoiceAudioPlayer
import com.dra.app.harness.VoiceMessageStorage
import com.dra.app.harness.VoiceTtsEngine
import com.dra.app.harness.WirelessAdbEngine
import com.dra.app.harness.WorkspaceArtifactEngine
import com.dra.app.harness.WorkspaceManager

/**
 * Application-wide singleton wiring the embedded local Drawork harness,
 * BYOK gateway, local runtimes, and session persistence.
 */
class DraApp : Application() {
    lateinit var workspaces: WorkspaceManager private set
    lateinit var fs: EngineFs private set
    lateinit var net: EngineNet private set
    lateinit var runtimes: EngineRuntimes private set
    lateinit var memory: MemoryStore private set
    lateinit var skills: SkillStore private set
    lateinit var skillSdk: SkillSdkEngine private set
    lateinit var mcp: McpManager private set
    lateinit var market: PluginMarket private set
    lateinit var byok: ByokStore private set
    lateinit var gateway: LlmGateway private set
    lateinit var backends: OfficialBackendEngine private set
    lateinit var linux: LinuxContainerEngine private set
    lateinit var wirelessAdb: WirelessAdbEngine private set
    lateinit var phoneControl: PhoneControlEngine private set
    lateinit var phoneUseConfig: PhoneUseConfigStore private set
    lateinit var phoneUseVirtualDisplay: PhoneUseVirtualDisplayEngine private set
    lateinit var phoneUse: PhoneUseEngine private set
    lateinit var videoFrames: VideoFrameEngine private set
    lateinit var kernelConfig: GlobalKernelConfig private set
    lateinit var scheduler: AutomationScheduler private set
    lateinit var subagentTemplates: SubagentTemplateStore private set
    lateinit var kernelTasks: KernelTaskStore private set
    lateinit var artifacts: WorkspaceArtifactEngine private set
    lateinit var budget: BudgetLedgerStore private set
    lateinit var harness: AgentHarness private set
    lateinit var sessions: SessionStore private set
    lateinit var drule: DruleStore private set
    lateinit var spaces: AgentSpaceStore private set
    lateinit var avatarStore: AvatarProfileStore private set
    lateinit var offlineAsr: OfflineAsrEngine private set
    lateinit var voiceStorage: VoiceMessageStorage private set
    lateinit var voicePlayer: VoiceAudioPlayer private set
    lateinit var voiceTts: VoiceTtsEngine private set
    lateinit var checkpoints: TurnCheckpointStore private set
    lateinit var appState: com.dra.app.vm.AppState private set

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        instance = this
        DynamicIslandBridge.ensureChannels(this)
        HeadlessWebBridge.init(this)
        avatarStore = AvatarProfileStore(this)
        offlineAsr = OfflineAsrEngine(this)
        voiceStorage = VoiceMessageStorage(this)
        voicePlayer = VoiceAudioPlayer()
        voiceTts = VoiceTtsEngine(this)
        checkpoints = TurnCheckpointStore(this)
        TurnsLedger.open(filesDir)
        workspaces = WorkspaceManager(this)
        fs = EngineFs(workspaces)
        videoFrames = VideoFrameEngine(this, workspaces)
        kernelConfig = GlobalKernelConfig(this)
        scheduler = AutomationScheduler(this)
        subagentTemplates = SubagentTemplateStore(this)
        kernelTasks = KernelTaskStore(this)
        kernelTasks.markInterruptedOnColdBoot()
        artifacts = WorkspaceArtifactEngine(this)
        budget = BudgetLedgerStore(this)
        PhoneHttp.bindContext(this)
        PhoneHttp.proxyConfigProvider = {
            val sp = getSharedPreferences("dra_net_proxy", Context.MODE_PRIVATE)
            PhoneProxyConfig(
                mode = sp.getString("mode", "auto").orEmpty().ifBlank { "auto" },
                host = sp.getString("host", "").orEmpty(),
                port = sp.getInt("port", 7890)
            )
        }
        net = EngineNet(
            workspaces,
            fs,
            avoidBaseProvider = { "" },
            videoFrames = videoFrames
        )
        runtimes = EngineRuntimes(this, workspaces)
        memory = MemoryStore(this)
        skills = SkillStore(this)
        skillSdk = SkillSdkEngine(this)
        phoneControl = PhoneControlEngine(this)
        wirelessAdb = WirelessAdbEngine(this)
        linux = LinuxContainerEngine(this, workspaces)
        phoneUseConfig = PhoneUseConfigStore(this)
        phoneUseVirtualDisplay = PhoneUseVirtualDisplayEngine(this, wirelessAdb)
        phoneUse = PhoneUseEngine(this, phoneUseConfig, phoneUseVirtualDisplay, phoneControl)
        mcp = McpManager(this, workspaces, phoneControl)
        market = PluginMarket(runtimes, skills, mcp)
        byok = ByokStore(this)
        gateway = LlmGateway()
        backends = OfficialBackendEngine(this, workspaces, runtimes, phoneUseVirtualDisplay, gateway, wirelessAdb, linux)
        harness = AgentHarness(workspaces, fs, net, runtimes, memory, skills, mcp, market, gateway, phoneControl, videoFrames, kernelConfig, scheduler, this, kernelTasks, artifacts, skillSdk, budget, phoneUse)
        sessions = SessionStore(this)
        drule = DruleStore(this)
        harness.restoreSubagents(sessions.all(includeArchived = true).flatMap { it.subagents })
        spaces = AgentSpaceStore(this)
        appState = com.dra.app.vm.AppState(this)
        scheduler.syncAllWorkManager()
        DruleProactiveScheduler.sync(this)
        // Auto-start & pre-warm every signed-in official backend in the background (staggered, non-blocking).
        appState.prewarmAllSignedInBackends()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            runCatching { backends.warmPool.reapIdleWorkers(forceAllIdle = true) }
        }
    }

    companion object {
        lateinit var instance: DraApp private set
    }
}
