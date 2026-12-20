package test;

import client.EsiosPriceService;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Scanner;

final class MainTestHarness {
    private MainTestHarness() {
    }

    static void runCalculator(Scanner scanner, EsiosPriceService priceService) throws IOException {
        invoke("runCalculator", new Class<?>[]{Scanner.class, EsiosPriceService.class},
                scanner, priceService);
    }

    static void runNonInteractive(String[] args, EsiosPriceService priceService) throws IOException {
        invoke("runNonInteractive", new Class<?>[]{String[].class, EsiosPriceService.class},
                args, priceService);
    }

    private static void invoke(String methodName, Class<?>[] parameterTypes, Object... arguments)
            throws IOException {
        try {
            Class<?> mainClass = Class.forName("Main");
            Method method = mainClass.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            method.invoke(null, arguments);
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new IOException("No se pudo preparar la ejecución de Main en el test.", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioException) {
                throw ioException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException("Falló la ejecución de Main en el test.", cause);
        }
    }
}
