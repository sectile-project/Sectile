package dev.sectile.microkernel.logger.plugin;

import dev.sectile.kernel.logger.Logger;
import dev.sectile.kernel.plugin.scope.provider.CloseableDependencyProvider;
import dev.sectile.kernel.plugin.scope.provider.ProtectedDependencyProvider;
import dev.sectile.microkernel.logger.WrappedLogger;
import org.jetbrains.annotations.NotNull;

public class LoggerDependencyProvider
  implements ProtectedDependencyProvider, CloseableDependencyProvider<Logger> {

  public volatile Logger wrapped;

  @Override
  @NotNull
  public Class<Logger> getType() {
    return Logger.class;
  }

  @NotNull
  @Override
  public Logger provide() {
    return wrapped;
  }

  public void flushIfBuffered() {
    if (!(wrapped instanceof PluginStartupLogger)) {
      return;
    }

    synchronized (this) {
      if (!(wrapped instanceof PluginStartupLogger startupLogger)) {
        return;
      }

      startupLogger.finishStartup();
      final Logger initial = startupLogger.getInitialLogger();
      wrapped = new WrappedLogger(
        initial,
        startupLogger.getPrefix(),
        "",
        initial.getLoggerFormatter()
      );
    }
  }

  @Override
  public void close() {
    flushIfBuffered();
  }
}
