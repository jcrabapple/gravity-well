package us.snakepit.gravitywell.service;

import android.content.pm.PackageInfo;
import android.os.Build;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

/**
 * Robolectric's ShadowPackageManager shadows only the deprecated Int overload of
 * getPackageArchiveInfo. On API 33+, PackageManager.getPackageArchiveInfo(String, PackageInfoFlags)
 * delegates directly to PackageParser, so this test-only shadow supplies the registered
 * PackageInfo for the test archive while allowing real PackageManager API 33 dispatch and
 * Robolectric's own APK parsing to proceed untouched.
 */
@Implements(
    className = "android.content.pm.PackageParser",
    isInAndroidSdk = false
)
public class Api33PackageParserShadow {
    public static final Map<String, PackageInfo> archives = new HashMap<>();
    public static String interceptedArchivePath = null;
    public static String lastParsedArchivePath = null;
    public static Integer lastFlags = null;

    @RealObject
    private Object realPackageParser;

    public static void reset() {
        archives.clear();
        interceptedArchivePath = null;
        lastParsedArchivePath = null;
        lastFlags = null;
    }

    @Implementation(minSdk = Build.VERSION_CODES.TIRAMISU)
    protected @ClassName("android.content.pm.PackageParser$Package") Object parsePackage(
        File packageFile,
        int flags,
        boolean useCaches
    ) {
        if (packageFile.getAbsolutePath().equals(interceptedArchivePath)) {
            lastParsedArchivePath = packageFile.getAbsolutePath();
            return null;
        }
        @SuppressWarnings("unchecked")
        Class<Object> parserClass = (Class<Object>) realPackageParser.getClass();
        return Shadow.directlyOn(
            realPackageParser,
            parserClass,
            "parsePackage",
            ReflectionHelpers.ClassParameter.from(File.class, packageFile),
            ReflectionHelpers.ClassParameter.from(int.class, flags),
            ReflectionHelpers.ClassParameter.from(boolean.class, useCaches)
        );
    }

    @Implementation(minSdk = Build.VERSION_CODES.TIRAMISU)
    protected static PackageInfo generatePackageInfo(
        @ClassName("android.content.pm.PackageParser$Package") Object p,
        int[] gids,
        int flags,
        long firstInstallTime,
        long lastUpdateTime,
        Set<String> grantedPermissions,
        @ClassName("android.content.pm.pkg.FrameworkPackageUserState") Object state
    ) throws ClassNotFoundException {
        if (p == null && interceptedArchivePath != null && interceptedArchivePath.equals(lastParsedArchivePath)) {
            lastFlags = flags;
            return archives.get(lastParsedArchivePath);
        }
        Class<?> parserClass = Class.forName("android.content.pm.PackageParser");
        Class<?> pkgClass = Class.forName("android.content.pm.PackageParser$Package");
        Class<?> stateClass = Class.forName("android.content.pm.pkg.FrameworkPackageUserState");
        return Shadow.directlyOn(
            parserClass,
            "generatePackageInfo",
            ReflectionHelpers.ClassParameter.from(pkgClass, p),
            ReflectionHelpers.ClassParameter.from(int[].class, gids),
            ReflectionHelpers.ClassParameter.from(int.class, flags),
            ReflectionHelpers.ClassParameter.from(long.class, firstInstallTime),
            ReflectionHelpers.ClassParameter.from(long.class, lastUpdateTime),
            ReflectionHelpers.ClassParameter.from(Set.class, grantedPermissions),
            ReflectionHelpers.ClassParameter.from(stateClass, state)
        );
    }
}
