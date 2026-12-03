package dev.sectile.microkernel.logger;

import dev.sectile.kernel.Kernel;
import dev.sectile.kernel.logger.Logger;
import dev.sectile.kernel.plugin.lifecycle.spi.PluginBoostrap;
import dev.sectile.kernel.plugin.lifecycle.spi.PluginLifecycle;
import dev.sectile.kernel.plugin.scope.PluginScope;
import dev.sectile.microkernel.Microkernel;
import dev.sectile.microkernel.logger.plugin.LoggerDependencyProvider;
import dev.sectile.microkernel.logger.plugin.PluginStartupLogger;
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader;
import org.jetbrains.annotations.NotNull;

public class MicrokernelLoggerFactory extends SimpleLoggerFactory {

  public MicrokernelLoggerFactory(final @NotNull Logger defaultLogger) {
    super(defaultLogger);
  }

  @Override
  public @NotNull Logger acquire(final @NotNull Object owner) {
    final PluginScope scope = Kernel.Companion.getPluginScopeFactory().acquireOrNull(owner);
    if (scope == null) {
      return super.acquire(owner);
    }

    final PluginClassLoader pluginClassLoader = resolvePluginClassLoader(owner);
    if (pluginClassLoader == null) {
      return super.acquire(owner);
    }

    final Logger logger = scope.get(Logger.class);

    if (logger != null) {
      return logger;
    }

    final LoggerDependencyProvider provider = new LoggerDependencyProvider();
    scope.put(provider);

    final String prefix = owner instanceof PluginLifecycle
      ? '[' + pluginClassLoader.getName() + ']' + ' '
      : '[' + pluginClassLoader.getName() + " - BOOTSTRAP] ";

    final Logger globalLogger = Kernel.Companion.getGlobalLogger();

    if (Microkernel.Companion.getInstance().getPluginConfig().getLogging().getStartupBuffer()) {
      return provider.wrapped = new PluginStartupLogger(globalLogger, prefix);
    }

    return provider.wrapped = new WrappedLogger(globalLogger, prefix, "", globalLogger.getLoggerFormatter());
  }

  private static PluginClassLoader resolvePluginClassLoader(final @NotNull Object owner) {
    if (owner.getClass().getClassLoader() instanceof PluginClassLoader pluginClassLoader) {
      return pluginClassLoader;
    }
    if (Thread.currentThread().getContextClassLoader() instanceof PluginClassLoader pluginClassLoader) {
      return pluginClassLoader;
    }
    return null;
  }
}
