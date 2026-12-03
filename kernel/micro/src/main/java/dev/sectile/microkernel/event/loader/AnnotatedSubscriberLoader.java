package dev.sectile.microkernel.event.loader;

import dev.sectile.kernel.event.Listener;
import dev.sectile.kernel.event.handler.EventHandler;
import dev.sectile.kernel.logger.Logger;
import dev.sectile.microkernel.event.executor.ListenerMethodHandleExecutor;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public final class AnnotatedSubscriberLoader {

  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  private final Logger logger;

  public AnnotatedSubscriberLoader(final Logger logger) {
    this.logger = logger;
  }

  public List<EventHandler> load(final Object object) {
    final Class<?> sourceClass = object.getClass();
    final Method[] methods = sourceClass.getDeclaredMethods();
    if (methods.length == 0) {
      logger.info("The class %s don't contains any method", sourceClass);
      return List.of();
    }

    List<EventHandler> listeners = List.of();

    for (final Method method : methods) {
      final Listener listener = method.getAnnotation(Listener.class);
      if (listener == null) {
        continue;
      }

      if (Modifier.isStatic(method.getModifiers())) {
        logger.warn(
            "Error trying to load the listener "
                + method.getName()
                + " in the class "
                + sourceClass
                + ". The method cannot be static");
        continue;
      }

      if (method.getParameterCount() != 1) {
        logger.warn(
            "Error trying to load the listener "
                + method.getName()
                + " in the class "
                + sourceClass
                + ". The method need be exactly 1 parameter");
        continue;
      }
      final MethodHandle methodHandle;
      try {
        methodHandle = LOOKUP.unreflect(method);
      } catch (final IllegalAccessException e) {
        logger.error(
            "Error trying to load the listener "
                + method.getName()
                + " in the class "
                + sourceClass,
            e);
        continue;
      }

      final Class<?> firstParameter = methodHandle.type().parameterType(1);
      final MethodHandle adaptedHandle =
          methodHandle.asType(MethodType.methodType(void.class, Object.class, Object.class));

      if (listeners.isEmpty()) {
        listeners = new ArrayList<>(methods.length);
      }
      listeners.add(
          new EventHandler(
              firstParameter,
              new ListenerMethodHandleExecutor(
                  logger, object, listener.ignoreCancelled(), adaptedHandle),
              listener.phase(),
              listener.priority()));
    }

    return listeners;
  }
}
