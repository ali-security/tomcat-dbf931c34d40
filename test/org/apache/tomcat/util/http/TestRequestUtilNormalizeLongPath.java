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
package org.apache.tomcat.util.http;

import org.junit.Assert;
import org.junit.Test;

/*
 * Normalization must be linear in the length of the path. Long runs of '/' and many '.' / '..' segments must not
 * trigger quadratic behaviour. These are kept out of the Parameterized TestRequestUtilNormalize as the test name would
 * include the very long inputs.
 */
public class TestRequestUtilNormalizeLongPath {

    private static final int COUNT = 200000;


    @Test(timeout = 30000)
    public void testLongRunOfSlashes() {
        String input = "/a" + "/".repeat(COUNT) + "b";
        Assert.assertEquals("/a/b", RequestUtil.normalize(input));
    }


    @Test(timeout = 30000)
    public void testManySingleDotSegments() {
        String input = "/a" + "/.".repeat(COUNT) + "/b";
        Assert.assertEquals("/a/b", RequestUtil.normalize(input));
    }


    @Test(timeout = 30000)
    public void testManyDoubleDotSegments() {
        String input = "/x".repeat(COUNT) + "/..".repeat(COUNT) + "/b";
        Assert.assertEquals("/b", RequestUtil.normalize(input));
    }


    @Test(timeout = 30000)
    public void testManyDoubleDotSegmentsOutsideContext() {
        String input = "/x".repeat(COUNT) + "/..".repeat(COUNT + 1) + "/b";
        Assert.assertNull(RequestUtil.normalize(input));
    }


    @Test(timeout = 30000)
    public void testMixedSegmentsTrailingSlash() {
        String input = "/a" + "//./x/..".repeat(COUNT) + "/";
        Assert.assertEquals("/a/", RequestUtil.normalize(input));
    }
}
