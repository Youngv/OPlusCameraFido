package io.github.youngv.opluscamerafido;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure-Java helpers for detecting FIDO hybrid QR payloads and deciding when to
 * retarget ColorOS camera/scanner FIDO intents to Google Play Services.
 */
public final class FidoUriHelper {
    public static final String GMS_PACKAGE = "com.google.android.gms";
    public static final String CAMERA_PACKAGE = "com.oplus.camera";
    public static final String OCR_SCANNER_PACKAGE = "com.coloros.ocrscanner";

    private static final String PREFIX_UPPER = "FIDO:/";
    private static final String PREFIX_LOWER = "fido:/";

    private static final Set<String> SUPPORTED_SCOPES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(CAMERA_PACKAGE, OCR_SCANNER_PACKAGE))
    );

    private static final Set<String> OPPO_FIDO_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("com.fido.fido2client", "com.oplus.credential"))
    );

    private FidoUriHelper() {}

    public static boolean isSupportedScope(String packageName) {
        return packageName != null && SUPPORTED_SCOPES.contains(packageName);
    }

    /**
     * Validates and normalizes a FIDO hybrid QR URI (e.g. {@code FIDO:/012345...}).
     *
     * <p>Android's {@code IntentFilter} scheme matching is case-sensitive and GMS registers
     * {@code FIDO} and {@code fido}, so mixed-case schemes like {@code Fido:/...} are
     * normalized to {@code FIDO:/...}. Returns {@code null} for non-FIDO or malformed strings.
     */
    public static String normalizeFidoUri(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() <= PREFIX_UPPER.length()) {
            return null;
        }
        if (!trimmed.regionMatches(true, 0, PREFIX_LOWER, 0, PREFIX_LOWER.length())) {
            return null;
        }
        for (int i = PREFIX_UPPER.length(); i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                return null;
            }
        }
        if (trimmed.startsWith(PREFIX_UPPER) || trimmed.startsWith(PREFIX_LOWER)) {
            return trimmed;
        }
        return PREFIX_UPPER + trimmed.substring(PREFIX_UPPER.length());
    }

    /**
     * Returns {@code true} when an {@code ACTION_VIEW} FIDO intent targeting the given
     * package/component should be redirected to Google Play Services.
     */
    public static boolean shouldRetargetTarget(String intentPackage, String componentPackage) {
        String effective = (componentPackage != null && !componentPackage.isEmpty())
                ? componentPackage
                : intentPackage;
        if (effective == null || effective.isEmpty()) {
            return true;
        }
        if (GMS_PACKAGE.equals(effective)) {
            return false;
        }
        return OPPO_FIDO_PACKAGES.contains(effective);
    }

    /**
     * Extracts a normalized {@code FIDO:/...} URI from an OPlus ScanEngine entity object
     * ({@code ParseData}, {@code RouterData}, or obfuscated equivalents like {@code kq.g})
     * without hardcoding obfuscated field names.
     */
    public static String extractFidoUriFromEntity(Object entity) {
        if (entity == null) {
            return null;
        }
        if (entity instanceof CharSequence) {
            return normalizeFidoUri(entity.toString());
        }

        // Fast path for unobfuscated scanengine classes (e.g. com.coloros.ocrscanner).
        try {
            Method getter = entity.getClass().getMethod("getDisplayResult");
            if (getter.getReturnType() == String.class) {
                Object val = getter.invoke(entity);
                if (val instanceof String) {
                    String normalized = normalizeFidoUri((String) val);
                    if (normalized != null) {
                        return normalized;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall through to structural field inspection.
        }

        // Fallback for R8/ProGuard obfuscated entities (e.g. kq.g in com.oplus.camera).
        Class<?> cls = entity.getClass();
        while (cls != null && cls != Object.class) {
            Field[] fields = cls.getDeclaredFields();
            for (Field field : fields) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object val = field.get(entity);
                    if (val instanceof String) {
                        String normalized = normalizeFidoUri((String) val);
                        if (normalized != null) {
                            return normalized;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }
}
