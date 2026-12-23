package org.dreamwork.dsi.embedded.httpd.starter;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServlet;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.Wrapper;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.valves.rewrite.RewriteValve;
import org.apache.tomcat.util.scan.StandardJarScanner;
import org.dreamwork.dsi.embedded.httpd.annotation.AWebPackages;
import org.dreamwork.dsi.embedded.httpd.support.BackendServlet;
import org.dreamwork.dsi.embedded.httpd.support.WebComponentHelper;
import org.dreamwork.dsi.embedded.httpd.support.WebComponentScanner;
import org.dreamwork.dsi.embedded.httpd.support.websocket.InternalWebsocketScanner;
import org.dreamwork.injection.AConfigured;
import org.dreamwork.injection.AInjectionContext;
import org.dreamwork.injection.IObjectContext;
import org.dreamwork.injection.ScannerHelper;
import org.dreamwork.injection.util.FileUtil;
import org.dreamwork.util.CollectionCreator;
import org.dreamwork.util.StringUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.dreamwork.injection.IObjectContext.CONTEXT_DESCRIBER;
import static org.dreamwork.util.CollectionHelper.isNotEmpty;

@Resource
public class EmbeddedTomcatStarter {
    private final Logger logger = LoggerFactory.getLogger (EmbeddedTomcatStarter.class);

    private final Tomcat tomcat = new Tomcat ();

    @AConfigured ("${embedded.httpd.context-path}")
    private String contextPath = "/";

    @AConfigured ("${embedded.httpd.base}")
    private String docBase = "../webapp";

    @AConfigured ("${embedded.httpd.port}")
    private int port = 9090;

    @AConfigured ("${embedded.httpd.host}")
    private String host = "127.0.0.1";

    @AConfigured ("${embedded.httpd.views.extension}")
    private String ext = ".jsp";

    @AConfigured ("${embedded.httpd.api-mapping}")
    private String mapping = "/apis";

    @AConfigured ("${embedded.httpd.delegate.enabled}")
    private boolean delegate = false;

    @AConfigured ("${embedded.httpd.multipart.location}")
    private String multipartLocation;

    @AConfigured ("${embedded.httpd.multipart.file-size}")
    private int fileSize = (1 << 24) * 2;

    @AConfigured ("${embedded.httpd.multipart.max-file-size}")
    private int maxFilesSize = (1 << 24) * 10;

    @AConfigured ("${embedded.httpd.multipart.max-request-size}")
    private int maxRequestSize = (1 << 24) * 50;

    @Resource
    private IObjectContext context;

    private StandardContext webContext;

    private MultipartConfigElement multipartConfig;

    @SuppressWarnings ("unused")
    public String getContextPath () {
        return contextPath;
    }

    @SuppressWarnings ("unused")
    public void setContextPath (String contextPath) {
        this.contextPath = contextPath;
    }

    @SuppressWarnings ("unused")
    public String getDocBase () {
        return docBase;
    }

    @SuppressWarnings ("unused")
    public void setDocBase (String docBase) {
        this.docBase = docBase;
    }

    @SuppressWarnings ("unused")
    public int getPort () {
        return port;
    }

    @SuppressWarnings ("unused")
    public void setPort (int port) {
        this.port = port;
    }

    @SuppressWarnings ("unused")
    public String getHost () {
        return host;
    }

    @SuppressWarnings ("unused")
    public void setHost (String host) {
        this.host = host;
    }

    @SuppressWarnings ("unused")
    public String getMapping () {
        return mapping;
    }

    @SuppressWarnings ("unused")
    public void setMapping (String mapping) {
        this.mapping = mapping;
    }

    public String getExt () {
        return ext;
    }

    public void setExt (String ext) {
        this.ext = ext;
    }

    public boolean isDelegate () {
        return delegate;
    }

    public void setDelegate (boolean delegate) {
        this.delegate = delegate;
    }

    @PostConstruct
    public void startTomcat () throws Exception {
        if (logger.isTraceEnabled ()) {
            logger.trace ("starting embedded tomcat ...");
            logger.trace ("    context-path = {}", contextPath);
            logger.trace ("        doc-base = {}", docBase);
            logger.trace ("            port = {}", port);
            logger.trace ("            host = {}", host);
        }

        String tmpdir = FileUtil.getTempDir ();

        var base = new File (tmpdir, ".embedded-httpd");
        if (!base.exists () && !base.mkdirs ()) {
            throw new IOException ("cannot create base dir: " + base.getCanonicalPath ());
        }

        var serverRoot = new File (tmpdir, "webapps");
        if (!serverRoot.exists () && !serverRoot.mkdirs ()) {
            throw new IOException ("cannot create webapps dir: " + serverRoot.getCanonicalPath ());
        }

        var root = new File (serverRoot, "ROOT");
        if (!root.exists () && !root.mkdirs ()) {
            throw new IOException ("cannot create root dir: " + root.getCanonicalPath ());
        }

        if (StringUtil.isEmpty (multipartLocation)) {
            // 构建内置默认的 multipart-location
            File dir = new File (tmpdir, "multipart");
            if (!dir.exists () && !dir.mkdirs ()) {
                throw new IOException ("cannot create multipart dir: " + dir.getCanonicalPath ());
            }
            multipartLocation = dir.getCanonicalPath ();
        }

        // 扫描 websocket 组件
        InternalWebsocketScanner.setContext (context);

        // @since 2.1.2
        // 设置 Websocket 实例化注入的 Context
        WebComponentHelper.setContext (context);

        tomcat.setBaseDir (base.getCanonicalPath ());
        tomcat.setPort (port);
        tomcat.getServer ().setAddress (host);
        tomcat.setHostname (host);
        tomcat.getConnector ();
        if (contextPath.charAt (0) != '/') {
            contextPath = '/' + contextPath;
        }

        File webapp = new File (docBase);
        if (!webapp.exists ()) {
            webapp = new File (serverRoot, contextPath);
            if (!webapp.exists () && !webapp.mkdirs ()) {
                throw new IOException ("cannot find webapp: " + webapp.getCanonicalPath ());
            }
        }

        final ClassLoader currentLoader = getClass ().getClassLoader ();
        webContext = (StandardContext) tomcat.addWebapp (contextPath, webapp.getCanonicalPath ());

        RewriteValve valve = new RewriteValve ();
        webContext.getPipeline ().addValve (valve);

        var scanner = (StandardJarScanner) webContext.getJarScanner ();
        if (scanner != null) {
            scanner.setScanManifest (false);
        }

        // 设置tomcat上下文的classloader为当前类的classloader，
        // 确保所有类能够在正确的作用域内被加载
        webContext.setParentClassLoader (currentLoader);
        context.register ("webContext", webContext.getServletContext ());
        ServletContext app = webContext.getServletContext ();
        webContext.addWelcomeFile ("index.htm");
        webContext.addWelcomeFile ("index.html");
        webContext.addWelcomeFile ("index.jsp");
        webContext.addWelcomeFile ("index.jasmine");
        // 在 ServletContext 中设置 IObjectContext 实例，键名为 org.dreamwork.injection.IObjectContext
        app.setAttribute (IObjectContext.class.getCanonicalName (), context);
        app.setAttribute ("embedded.httpd.views.extension", ext);
        if (delegate)
            app.setAttribute ("embedded.httpd.delegate.enabled", true);

        // @since 1.1.0
        scanWebComponents (context);

        Wrapper w = Tomcat.addServlet (webContext, "apis", BackendServlet.class.getCanonicalName ());
        MultipartConfigElement conf = new MultipartConfigElement (multipartLocation, maxFilesSize, maxRequestSize, fileSize);
        w.setMultipartConfigElement (conf);
        w.setAsyncSupported (true);
        multipartConfig = conf;

        w.setParentClassLoader (currentLoader);
        if (mapping.charAt (0) != '/') {
            mapping = '/' + mapping;
        }
        String leading;
        if (mapping.charAt (mapping.length () - 1) == '/') {
            leading = "*";
        } else {
            leading = "/*";
        }
        w.addMapping (mapping + leading);

        // patch rewrite
        // Tomcat RewriteValve 使用 Matcher.matches() 做整串匹配，条件正则须能匹配完整 URI
        final String PATTERN = """
        RewriteCond %{REQUEST_URI} !^#prefix#(/.*)?$
        RewriteCond %{REQUEST_URI} !^.*\\.[a-zA-Z0-9]+$
        RewriteRule ^.*$ /index.html [L]
        """;
        String apiPrefix = mapping.endsWith ("/") ? mapping.substring (0, mapping.length () - 1) : mapping;
        String prefix = ("/".equals (contextPath) ? "" : contextPath) + apiPrefix;
        String config = PATTERN.replace ("#prefix#", prefix);
        valve.setConfiguration (config);

        tomcat.start ();
        logger.info ("embedded tomcat started.");
    }

    public void mapServlet (String servletName, Class<? extends HttpServlet> type, String... patterns) {
        Wrapper w = Tomcat.addServlet (webContext, servletName, type.getCanonicalName ());
        w.setParentClassLoader (getClass ().getClassLoader ());
        for (String p : patterns) {
            w.addMapping (p);
        }
    }

    @PreDestroy
    public void destroy () throws LifecycleException {
        tomcat.stop ();
        logger.info ("tomcat stopped.");
    }

    /**
     * 扫描web相关组件
     * @param context 托管容器
     * @throws Exception 如果扫描过程中发生任何异常
     * @since 1.1.0
     */
    private void scanWebComponents (IObjectContext context) throws Exception {
        ClassLoader loader = getClass ().getClassLoader ();
        var annotations = context.getContextAnnotation ();
        if (isNotEmpty (annotations)) {
            Set<String> set = new HashSet<> ();
            // @since 2.1.2, AInjectionContext.webComponentPackages 也合并进来
            var ic = (AInjectionContext) context.getBean (CONTEXT_DESCRIBER);
            if (ic != null) {
                if (isNotEmpty (ic.webComponentPackages ())) {
                    set.addAll (CollectionCreator.asSet (ic.webComponentPackages ()));
                }
            }
            for (var annotation : annotations) {
                if (annotation instanceof AWebPackages wp) {
                    String[] names = wp.packageNames ();
                    if (names == null || names.length == 0) {
                        names = wp.value ();
                    }
                    for (String base : names) {
                        set.add (base);
                        if (wp.recursive ()) {
                            ScannerHelper.fillPackageNames (loader, base, set);
                        }
                    }
                }
            }
            if (!set.isEmpty ()) {
                String[] names = set.toArray (new String[0]);
                WebComponentScanner scanner = new WebComponentScanner (webContext, multipartConfig);
                scanner.scan (names);
            }
        }
    }
}