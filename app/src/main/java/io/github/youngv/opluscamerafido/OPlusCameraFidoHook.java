package io.github.youngv.opluscamerafido;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Minimal Vector / LSPosed module that routes {@code FIDO:/...} Passkey QR codes scanned by
 * ColorOS / OnePlus stock camera ({@code com.oplus.camera}) and scanner
 * ({@code com.coloros.ocrscanner}) directly to Google Play Services ({@code com.google.android.gms})
 * instead of OPPO's {@code com.fido.fido2client} or browser search fallback.
 */
public final class OPlusCameraFidoHook implements IXposedHookLoadPackage {
    private static final String TAG = "OPlusCameraFido";
    private static final String SCANENGINE_ROUTER_CLASS = "com.oplus.scanengine.router.Router";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !FidoUriHelper.isSupportedScope(lpparam.packageName)) {
            return;
        }
        log("Loaded in " + lpparam.packageName);
        hookScanEngineRouter(lpparam.classLoader, lpparam.packageName);
        hookInstrumentationExecStartActivity(lpparam.packageName);
    }

    /**
     * Layer 1: Hook {@code com.oplus.scanengine.router.Router} structurally (without depending
     * on obfuscated method or entity class names). Catches FIDO QR codes even when
     * {@code FIDOParser} fails (e.g. {@code Fido2ClientCN} frozen, or in {@code ocrscanner}).
     */
    private void hookScanEngineRouter(ClassLoader classLoader, String packageName) {
        Class<?> routerClass = XposedHelpers.findClassIfExists(SCANENGINE_ROUTER_CLASS, classLoader);
        if (routerClass == null) {
            log("Router class not found in " + packageName + "; relying on Intent hook");
            return;
        }

        int hookedCount = 0;
        for (Method method : routerClass.getDeclaredMethods()) {
            if (method.isSynthetic() || method.isBridge()) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length < 2 || !hasContextParameter(params)) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    handleRouterCall(param, packageName);
                }
            });
            hookedCount++;
        }
        log("Hooked " + hookedCount + " Router method(s) in " + packageName);
    }

    private void handleRouterCall(XC_MethodHook.MethodHookParam param, String packageName) {
        Object[] args = param.args;
        if (args == null || args.length < 2) {
            return;
        }

        Context context = null;
        Object entityArg = null;
        String fidoUri = null;

        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            if (context == null && arg instanceof Context) {
                context = (Context) arg;
                continue;
            }
            if (fidoUri == null) {
                String extracted = FidoUriHelper.extractFidoUriFromEntity(arg);
                if (extracted != null) {
                    fidoUri = extracted;
                    entityArg = arg;
                }
            }
        }

        if (context == null || fidoUri == null) {
            return;
        }

        log("Intercepted Router FIDO QR in " + packageName + " (len=" + fidoUri.length() + ")");
        if (launchGmsFido(context, fidoUri)) {
            notifyRouterSuccessCallback(args, context, entityArg);
            param.setResult(null);
        }
    }

    /**
     * Layer 2: AOSP-only safety net on {@link Instrumentation#execStartActivity}. If a future
     * ColorOS update renames {@code scanengine.router.Router} or fires a FIDO VIEW intent
     * directly at {@code com.fido.fido2client}, retarget it to GMS transparently.
     */
    private void hookInstrumentationExecStartActivity(String packageName) {
        XposedBridge.hookAllMethods(Instrumentation.class, "execStartActivity", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object[] args = param.args;
                if (args == null || args.length == 0) {
                    return;
                }
                Context who = null;
                Intent intent = null;
                for (Object arg : args) {
                    if (who == null && arg instanceof Context) {
                        who = (Context) arg;
                    } else if (intent == null && arg instanceof Intent) {
                        intent = (Intent) arg;
                    }
                    if (who != null && intent != null) {
                        break;
                    }
                }
                if (who == null || intent == null) {
                    return;
                }
                if (!Intent.ACTION_VIEW.equals(intent.getAction())) {
                    return;
                }
                String fidoUri = FidoUriHelper.normalizeFidoUri(intent.getDataString());
                if (fidoUri == null) {
                    return;
                }
                ComponentName component = intent.getComponent();
                String componentPkg = component != null ? component.getPackageName() : null;
                String originalTarget = componentPkg != null ? componentPkg : intent.getPackage();
                if (!FidoUriHelper.shouldRetargetTarget(intent.getPackage(), componentPkg)) {
                    return;
                }
                if (!canGmsHandle(who, fidoUri)) {
                    log("GMS unavailable for FIDO intent in " + packageName + "; keeping original target");
                    return;
                }
                intent.setComponent(null);
                intent.setData(Uri.parse(fidoUri));
                intent.setPackage(FidoUriHelper.GMS_PACKAGE);
                log("Retargeted FIDO intent in " + packageName + " from " + originalTarget + " to GMS");
            }
        });
    }

    private static boolean hasContextParameter(Class<?>[] params) {
        for (Class<?> param : params) {
            if (Context.class.isAssignableFrom(param)) {
                return true;
            }
        }
        return false;
    }

    private static boolean canGmsHandle(Context context, String fidoUri) {
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse(fidoUri));
            probe.setPackage(FidoUriHelper.GMS_PACKAGE);
            return pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY) != null;
        } catch (Throwable t) {
            log("Failed to probe GMS FIDO handler: " + t);
            return false;
        }
    }

    private static boolean launchGmsFido(Context context, String fidoUri) {
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(fidoUri));
            intent.setPackage(FidoUriHelper.GMS_PACKAGE);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            ResolveInfo resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved == null || resolved.activityInfo == null) {
                log("No GMS activity resolved for FIDO URI; falling back to original router");
                return false;
            }
            context.startActivity(intent);
            log("Launched GMS Passkey activity: " + resolved.activityInfo.name);
            return true;
        } catch (Throwable t) {
            log("Failed to launch GMS Passkey activity: " + t);
            return false;
        }
    }

    private static void notifyRouterSuccessCallback(Object[] args, Context context, Object entityArg) {
        for (Object arg : args) {
            if (arg == null || arg == context || arg == entityArg) {
                continue;
            }
            // Unobfuscated IResultRouterCallback in com.coloros.ocrscanner: onSuccess(String, boolean)
            try {
                Method onSuccess = arg.getClass().getMethod("onSuccess", String.class, boolean.class);
                onSuccess.invoke(arg, FidoUriHelper.GMS_PACKAGE, false);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    private static void log(String message) {
        XposedBridge.log("[" + TAG + "] " + message);
    }
}
