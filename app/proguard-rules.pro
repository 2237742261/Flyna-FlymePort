# libxposed 通过 META-INF/xposed/java_init.list 里的全限定类名反射创建模块入口，
# R8 一旦重命名就会找不到类、模块整体失效。
-keep class io.github.mangi.flyna.ModuleMain { *; }

# 保留 Xposed 模块入口基类的公开方法签名（框架按类/方法调用）。
-keepclassmembers class * extends io.github.libxposed.api.XposedModule {
    <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onSystemServerStarting(io.github.libxposed.api.XposedModuleInterface$SystemServerStartingParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
}
