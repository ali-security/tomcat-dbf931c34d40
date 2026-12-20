/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.catalina.core;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleEvent;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.ExpandWar;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.compat.JreCompat;

public class TestOpenSSLLifecycleListener {

    @Test
    public void testFIPSModeDefault() {
        OpenSSLLifecycleListener listener = new OpenSSLLifecycleListener();
        Assert.assertEquals("off", listener.getFIPSMode());
    }


    /*
     * Not all of the systems used to run the tests support FIPS mode. This test does not depend on that support.
     * Whether it is because Java 22 is not available, the OpenSSL library is not available or FIPS mode is not
     * available, a request for FIPS mode must either result in FIPS mode being active or initialization failing.
     */
    @Test
    public void testFIPSModeRequested() {
        Server server = new StandardServer();
        OpenSSLLifecycleListener listener = new OpenSSLLifecycleListener();
        listener.setFIPSMode("on");

        // The requested mode must not be lost if the FFM based OpenSSL support is not available
        Assert.assertEquals("on", listener.getFIPSMode());

        boolean initFailed = false;
        boolean fipsModeActive = false;
        try {
            listener.lifecycleEvent(new LifecycleEvent(server, Lifecycle.BEFORE_INIT_EVENT, null));
            fipsModeActive = listener.isFIPSModeActive();
        } catch (Error e) {
            initFailed = true;
        } finally {
            listener.lifecycleEvent(new LifecycleEvent(server, Lifecycle.AFTER_DESTROY_EVENT, null));
        }

        Assert.assertTrue("FIPS mode was requested but is not active and initialization did not fail",
                initFailed || fipsModeActive);
    }


    /*
     * When the FFM API is not available (Java 17 to 21) the FFM based OpenSSL support cannot provide FIPS mode. A
     * request for FIPS mode must not be silently ignored in that case: the server must fail to initialise. On a JRE
     * that does provide the FFM API, the JRE detection is forced to report that the FFM API is unavailable.
     */
    @Test
    public void testFIPSModeRequestedWithoutFFMFailsServerInit() throws Exception {
        Boolean originalJre22Available = null;
        try {
            if (JreCompat.isJre22Available()) {
                originalJre22Available = setJre22Available(false);
                Assume.assumeTrue("Unable to force the code path used when the FFM API is not available",
                        originalJre22Available != null && !JreCompat.isJre22Available());
            }

            StandardServer server = new StandardServer();
            OpenSSLLifecycleListener listener = new OpenSSLLifecycleListener();
            listener.setFIPSMode("on");
            server.addLifecycleListener(listener);

            // The requested mode must not be lost when the FFM based OpenSSL support is not available
            Assert.assertEquals("on", listener.getFIPSMode());

            LifecycleException initFailure = null;
            try {
                server.init();
            } catch (LifecycleException e) {
                initFailure = e;
            }
            Assert.assertNotNull("Server initialised without the FFM API although FIPS mode was requested",
                    initFailure);
            Assert.assertTrue(initFailure.getCause() instanceof Error);
            Assert.assertEquals(OpenSSLLifecycleListener.sm.getString("openssllistener.initializeFIPSFailed"),
                    initFailure.getCause().getMessage());
            Assert.assertEquals(LifecycleState.FAILED, server.getState());
        } finally {
            if (originalJre22Available != null) {
                setJre22Available(originalJre22Available.booleanValue());
            }
        }
    }


    @Test
    public void testFIPSRequestedButNotActiveThrowsError() {
        TesterOpenSSLLifecycleListener listener = new TesterOpenSSLLifecycleListener("on", false);
        StandardServer server = new StandardServer();
        Error error = null;
        try {
            listener.lifecycleEvent(new LifecycleEvent(server, Lifecycle.BEFORE_INIT_EVENT, null));
        } catch (Error e) {
            error = e;
        } finally {
            listener.lifecycleEvent(new LifecycleEvent(server, Lifecycle.AFTER_DESTROY_EVENT, null));
        }
        Assert.assertNotNull("Initialization must fail when FIPS mode is requested but not active", error);
        Assert.assertEquals(OpenSSLLifecycleListener.sm.getString("openssllistener.initializeFIPSFailed"),
                error.getMessage());
    }


    @Test
    public void testFIPSRequestedButNotActiveFailsServerInit() throws Exception {
        doTestServerInitFails(new TesterOpenSSLLifecycleListener("on", false));
    }


    @Test
    public void testFIPSRequiredButNotActiveFailsServerInit() throws Exception {
        doTestServerInitFails(new TesterOpenSSLLifecycleListener("require", false));
    }


    @Test
    public void testFIPSEnterButNotActiveFailsServerInit() throws Exception {
        doTestServerInitFails(new TesterOpenSSLLifecycleListener("enter", false));
    }


    @Test
    public void testFIPSRequestedButNotActivePreventsEmbeddedStart() throws Exception {
        Path tmpDir = Paths.get(System.getProperty("tomcat.test.temp", "output/tmp"));
        Files.createDirectories(tmpDir);
        File baseDir = Files.createTempDirectory(tmpDir, "openssl-fips-").toFile();
        Tomcat tomcat = new Tomcat();
        try {
            tomcat.setBaseDir(baseDir.getAbsolutePath());
            tomcat.setPort(0);
            Connector connector = tomcat.getConnector();
            tomcat.getServer().addLifecycleListener(new TesterOpenSSLLifecycleListener("on", false));

            LifecycleException startFailure = null;
            try {
                tomcat.start();
            } catch (LifecycleException e) {
                startFailure = e;
            }
            Assert.assertNotNull("Embedded Tomcat must not start when FIPS mode is requested but not active",
                    startFailure);
            Assert.assertTrue(startFailure.getCause() instanceof Error);
            Assert.assertEquals(LifecycleState.FAILED, tomcat.getServer().getState());
            Assert.assertFalse(connector.getState().isAvailable());
            Assert.assertNotEquals(LifecycleState.STARTED, connector.getState());
        } finally {
            try {
                tomcat.stop();
                tomcat.destroy();
            } catch (LifecycleException e) {
                // Ignore - clean-up only
            }
            ExpandWar.delete(baseDir);
        }
    }


    @Test
    public void testFIPSRequestedAndActive() throws Exception {
        doTestServerInitSucceeds(new TesterOpenSSLLifecycleListener("on", true));
    }


    @Test
    public void testFIPSOff() throws Exception {
        doTestServerInitSucceeds(new TesterOpenSSLLifecycleListener("off", false));
    }


    @Test
    public void testFIPSNotSet() throws Exception {
        doTestServerInitSucceeds(new TesterOpenSSLLifecycleListener(null, false));
    }


    private void doTestServerInitFails(OpenSSLLifecycleListener listener) throws Exception {
        StandardServer server = new StandardServer();
        server.addLifecycleListener(listener);
        LifecycleException initFailure = null;
        try {
            server.init();
        } catch (LifecycleException e) {
            initFailure = e;
        }
        Assert.assertNotNull("Server must not initialise when FIPS mode is requested but not active", initFailure);
        Assert.assertTrue(initFailure.getCause() instanceof Error);
        Assert.assertEquals(OpenSSLLifecycleListener.sm.getString("openssllistener.initializeFIPSFailed"),
                initFailure.getCause().getMessage());
        Assert.assertEquals(LifecycleState.FAILED, server.getState());
    }


    private void doTestServerInitSucceeds(OpenSSLLifecycleListener listener) throws Exception {
        StandardServer server = new StandardServer();
        server.addLifecycleListener(listener);
        server.init();
        Assert.assertEquals(LifecycleState.INITIALIZED, server.getState());
        server.destroy();
        Assert.assertEquals(LifecycleState.DESTROYED, server.getState());
    }


    /*
     * Changes the value reported by JreCompat.isJre22Available() and returns the previous value or null if the value
     * could not be changed.
     */
    private static Boolean setJre22Available(boolean value) {
        try {
            // Ensure JreCompat is initialised so the static initialiser does not overwrite the new value
            boolean original = JreCompat.isJre22Available();
            Field field = JreCompat.class.getDeclaredField("jre22Available");
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            Object base = unsafeClass.getMethod("staticFieldBase", Field.class).invoke(unsafe, field);
            Object offset = unsafeClass.getMethod("staticFieldOffset", Field.class).invoke(unsafe, field);
            unsafeClass.getMethod("putBooleanVolatile", Object.class, long.class, boolean.class).invoke(unsafe, base,
                    offset, Boolean.valueOf(value));
            return Boolean.valueOf(original);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }


    /*
     * Reports a fixed FIPS mode status so the fail-closed handling can be tested without a FIPS capable OpenSSL
     * library.
     */
    private static class TesterOpenSSLLifecycleListener extends OpenSSLLifecycleListener {

        private final boolean fipsModeActive;

        TesterOpenSSLLifecycleListener(String fipsMode, boolean fipsModeActive) {
            setFIPSMode(fipsMode);
            this.fipsModeActive = fipsModeActive;
        }

        @Override
        public boolean isFIPSModeActive() {
            return fipsModeActive;
        }
    }
}
