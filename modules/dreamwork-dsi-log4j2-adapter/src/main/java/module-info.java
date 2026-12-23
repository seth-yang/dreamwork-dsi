module org.dreamwork.dsi.log4j2.adapter {
    requires transitive org.dreamwork.dsi.runtime;
    requires transitive dreamwork.base;
    requires org.apache.logging.log4j;
    requires org.apache.logging.log4j.core;

    exports org.dreamwork.injection.logging;

    opens org.dreamwork.injection.logging to
            dreamwork.base, org.dreamwork.dsi.runtime;
}
