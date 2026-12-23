package org.dreamwork.injection.util;

import org.dreamwork.util.StringUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

public class FileUtil {
    private static final Logger logger = LoggerFactory.getLogger (FileUtil.class);

    private static final String[] KEYS = {
            "APP.HOME", "APP_HOME", "APP-HOME",
            "app.home", "app_home", "app-home"
    };

    private static volatile String cachedTempDir;

    public static String getTempDir () {
        String dir = cachedTempDir;
        if (dir != null) {
            return dir;
        }
        synchronized (FileUtil.class) {
            if (cachedTempDir == null) {
                cachedTempDir = resolveTempDir ();
            }
            return cachedTempDir;
        }
    }

    /** 仅供测试清理缓存使用，生产代码请勿调用 */
    public static void resetCache () {
        cachedTempDir = null;
    }

    private static String resolveTempDir () {
        // 先找 -D 系统属性，再找环境变量，确保 -D 优先
        for (boolean fromSystemProperty : new boolean[]{true, false}) {
            for (String key : KEYS) {
                String root = fromSystemProperty ? System.getProperty (key) : System.getenv (key);
                if (StringUtil.isEmpty (root)) {
                    continue;
                }
                try {
                    String temp = tryCreateTempDir (Paths.get (root.trim ()));
                    if (temp != null) {
                        return temp;
                    }
                } catch (RuntimeException e) {
                    logger.debug ("invalid temp dir root '{}' from key {}", root, key, e);
                }
            }
        }

        try {
            // 回落到 libs/../
            var src = FileUtil.class.getProtectionDomain ().getCodeSource ();
            if (src != null && src.getLocation () != null) {
                Path loc = Paths.get (src.getLocation ().toURI ())
                        .toAbsolutePath ().normalize ();
                // loc 形如 /opt/myapp/lib/subtitle-finder-1.0.0.jar
                // 或 IDE 里的 /path/to/project/target/classes
                // 若来自构建工具的依赖缓存（如 IDEA 直接从 ~/.m2/repository 加载 jar），
                // 往上两级并不是应用根，跳过以免把 tmp 写进本地仓库，交由后续的 ../ 回落
                if (isDependencyCache (loc)) {
                    logger.debug ("code source '{}' is inside a dependency cache, skip", loc);
                } else {
                    Path dir = Files.isDirectory (loc) ? loc : loc.getParent ();
                    if (dir != null) {
                        dir = dir.getParent ();
                        if (dir != null) {
                            String temp = tryCreateTempDir (dir);
                            if (temp != null) {
                                return temp;
                            }
                        }
                    }
                }
            }
        } catch (URISyntaxException | RuntimeException e) {
            logger.debug ("cannot resolve temp dir from code source", e);
        }

        // 回落到 ../
        String temp = tryCreateTempDir (Paths.get (".."));
        if (temp != null) {
            return temp;
        }

        // 实在找不到，报错，终止程序
        throw new RuntimeException ("cannot find a writable tmp dir.");
    }

    /**
     * 判断 codeSource 是否位于构建工具的依赖缓存中（Maven 的 ~/.m2/repository、
     * Gradle 的 ~/.gradle/caches，或自定义的 <artifact>/<version>/<jar> 仓库布局）。
     * 这类目录下 jar 往上两级不是应用根，不能作为 app.home 的回落依据。
     */
    static boolean isDependencyCache (Path loc) {
        String path = loc.toAbsolutePath ().normalize ().toString ()
                .replace ('\\', '/').toLowerCase (Locale.ROOT);
        if (path.contains ("/.m2/") || path.contains ("/.gradle/")) {
            return true;
        }
        // 通用 Maven 仓库布局：<...>/<artifact>/<version>/<name>-<version>.jar
        Path jarDir = Files.isDirectory (loc) ? loc : loc.getParent ();
        if (jarDir != null && jarDir.getFileName () != null) {
            return jarDir.getFileName ().toString ().matches ("\\d+(\\.\\d+)+.*");
        }
        return false;
    }

    private static String tryCreateTempDir (Path root) {
        try {
            Path dir = root.toAbsolutePath ().normalize ();
            if (!Files.isDirectory (dir) || !Files.isWritable (dir)) {
                return null;
            }
            Path temp = dir.resolve ("tmp");
            if (Files.notExists (temp)) {
                Files.createDirectories (temp);
            }
            if (!Files.isDirectory (temp) || !Files.isWritable (temp)) {
                return null;
            }
            return temp.toAbsolutePath ().normalize ().toString ();
        } catch (IOException | RuntimeException e) {
            logger.debug ("cannot use '{}' as temp dir root", root, e);
            return null;
        }
    }
}
