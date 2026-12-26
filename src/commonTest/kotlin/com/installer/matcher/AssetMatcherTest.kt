package com.installer.matcher

import com.installer.model.CpuArch
import com.installer.model.PlatformOs
import com.installer.model.ReleaseAsset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AssetMatcherTest {

    private val sampleAssets = listOf(
        ReleaseAsset("MyApp-1.2.0-arm64.dmg", "https://example.com/arm64.dmg"),
        ReleaseAsset("MyApp-1.2.0-x86_64.dmg", "https://example.com/x64.dmg"),
        ReleaseAsset("MyApp-1.2.0-arm64.dmg.sha256", "https://example.com/arm64.dmg.sha256"),
        ReleaseAsset("MyApp-1.2.0-Setup-x64.exe", "https://example.com/setup-x64.exe"),
        ReleaseAsset("MyApp-1.2.0-Portable-x64.exe", "https://example.com/portable-x64.exe"),
        ReleaseAsset("MyApp-Uninstall.exe", "https://example.com/uninstall.exe"),
        ReleaseAsset("MyApp-1.2.0-x86_64.AppImage", "https://example.com/x64.AppImage"),
        ReleaseAsset("MyApp-1.2.0-arm64.AppImage", "https://example.com/arm64.AppImage"),
        ReleaseAsset("MyApp-1.2.0-x86_64.AppImage.zsync", "https://example.com/x64.AppImage.zsync"),
    )

    @Test
    fun selectsMatchingMacOsDmgForArch() {
        val arm = AssetMatcher.selectBestAsset(sampleAssets, PlatformOs.MACOS, CpuArch.ARM64)
        assertNotNull(arm)
        assertEquals("MyApp-1.2.0-arm64.dmg", arm.asset.name)

        val intel = AssetMatcher.selectBestAsset(sampleAssets, PlatformOs.MACOS, CpuArch.X64)
        assertNotNull(intel)
        assertEquals("MyApp-1.2.0-x86_64.dmg", intel.asset.name)
    }

    @Test
    fun selectsWindowsSetupExeAndExcludesUninstaller() {
        val win = AssetMatcher.selectBestAsset(sampleAssets, PlatformOs.WINDOWS, CpuArch.X64)
        assertNotNull(win)
        assertEquals("MyApp-1.2.0-Setup-x64.exe", win.asset.name)

        val portablePreferred = AssetMatcher.selectBestAsset(
            sampleAssets,
            PlatformOs.WINDOWS,
            CpuArch.X64,
            customPattern = "Portable",
        )
        assertNotNull(portablePreferred)
        assertEquals("MyApp-1.2.0-Portable-x64.exe", portablePreferred.asset.name)
    }

    @Test
    fun selectsLinuxAppImageForArchAndRejectsIncompatibleArch() {
        val linuxX64 = AssetMatcher.selectBestAsset(sampleAssets, PlatformOs.LINUX, CpuArch.X64)
        assertNotNull(linuxX64)
        assertEquals("MyApp-1.2.0-x86_64.AppImage", linuxX64.asset.name)

        val onlyArmLinux = listOf(ReleaseAsset("Tool-arm64.AppImage", "https://example.com/arm64.AppImage"))
        assertNull(AssetMatcher.selectBestAsset(onlyArmLinux, PlatformOs.LINUX, CpuArch.X64))
    }
}
