package com.um.payung;

import java.io.IOException;
import java.io.File;
import java.util.concurrent.atomic.AtomicInteger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import com.um.payung.ai.HazardClassifier;

public class HazardClassifierTest {

    private static final String TAG =
            "HAZARD_CLASSIFIER_TEST";

    // Test image resources
    private static final int[] TEST_IMAGES = {
            R.drawable.flood_test,
            R.drawable.fallen_tree_test,
            R.drawable.blocked_drain_test,
            R.drawable.unrelated_test
    };

    // Test case names
    private static final String[] TEST_NAMES = {
            "Flood Test",
            "Fallen Tree Test",
            "Blocked Drain Test",
            "Unrelated Image Test"
    };

    // Expected hazard classifications
    private static final String[] EXPECTED_TYPES = {
            "Flood",
            "Fallen Tree",
            "Blocked Drain",
            "Unknown"
    };

    public static void runTest(Context context) {

        Log.d(TAG, "Starting Phase 2 classification test suite");

        try {
            HazardClassifier classifier =
                    new HazardClassifier();

            // Start the first test
            runNextTest(
                    context.getApplicationContext(),
                    classifier,
                    0,
                    0
            );

        } catch (Exception error) {

            Log.e(TAG,
                    "TEST FAILED: Classifier initialization",
                    error);
        }
    }

    // Run each image test sequentially
    private static void runNextTest(
            Context context,
            HazardClassifier classifier,
            int index,
            int passedCount) {

        // All test cases completed
        if (index >= TEST_IMAGES.length) {

            Log.d(TAG, "============================");
            Log.d(TAG, "TEST SUITE COMPLETED");
            Log.d(TAG, "Total Tests: " + TEST_IMAGES.length);
            Log.d(TAG, "Passed: " + passedCount);
            Log.d(TAG, "Failed: "
                    + (TEST_IMAGES.length - passedCount));

            if (passedCount == TEST_IMAGES.length) {
                Log.d(TAG, "ALL TESTS PASSED");
            } else {
                Log.e(TAG, "SOME TESTS FAILED");
            }

            Log.d(TAG, "============================");
            return;
        }

        Log.d(TAG, "----------------------------");
        Log.d(TAG, "Starting: " + TEST_NAMES[index]);

        // Load the current test image
        Bitmap bitmap = BitmapFactory.decodeResource(
                context.getResources(),
                TEST_IMAGES[index]
        );

        if (bitmap == null) {

            Log.e(TAG, "TEST FAILED: Unable to load image");

            runNextTest(
                    context,
                    classifier,
                    index + 1,
                    passedCount
            );

            return;
        }

        long startTime = android.os.SystemClock.elapsedRealtime();

        ListenableFuture<HazardClassifier.ClassificationResult>
                response = classifier.classifyImage(bitmap);

        Futures.addCallback(
                response,
                new FutureCallback<HazardClassifier.ClassificationResult>() {

                    @Override
                    public void onSuccess(
                            HazardClassifier.ClassificationResult result) {

                        long elapsedTime =
                                android.os.SystemClock.elapsedRealtime()
                                        - startTime;

                        boolean passed = false;

                        if (result != null) {

                            Log.d(TAG, "Expected: "
                                    + EXPECTED_TYPES[index]);

                            Log.d(TAG, "Hazard Type: "
                                    + result.getHazardType());

                            Log.d(TAG, "Severity: "
                                    + result.getSeverity());

                            Log.d(TAG, "Reason: "
                                    + result.getReason());

                            Log.d(TAG, "Response Time: "
                                    + elapsedTime + " ms");

                            boolean typeCorrect =
                                    EXPECTED_TYPES[index].equals(
                                            result.getHazardType()
                                    );

                            boolean severityCorrect;

                            if ("Unknown".equals(EXPECTED_TYPES[index])) {

                                severityCorrect =
                                        "Unknown".equals(
                                                result.getSeverity()
                                        );

                            } else {

                                String severity = result.getSeverity();

                                severityCorrect =
                                        "Low".equals(severity)
                                                || "Medium".equals(severity)
                                                || "High".equals(severity);
                            }

                            passed = typeCorrect && severityCorrect;
                        }

                        if (passed) {

                            Log.d(TAG, "TEST PASSED: "
                                    + TEST_NAMES[index]);

                        } else {

                            Log.e(TAG, "TEST FAILED: "
                                    + TEST_NAMES[index]);
                        }

                        bitmap.recycle();

                        // Continue with the next image
                        runNextTest(
                                context,
                                classifier,
                                index + 1,
                                passedCount + (passed ? 1 : 0)
                        );
                    }

                    @Override
                    public void onFailure(Throwable error) {

                        Log.e(TAG,
                                "TEST FAILED: " + TEST_NAMES[index],
                                error);

                        bitmap.recycle();

                        // Continue even if this test fails
                        runNextTest(
                                context,
                                classifier,
                                index + 1,
                                passedCount
                        );
                    }
                },
                MoreExecutors.directExecutor()
        );
    }
    // Test image classification using a resource URI
    public static void runUriTest(Context context) {

        Log.d(TAG, "Starting URI classification test");

        Context appContext = context.getApplicationContext();

        // Create a URI pointing to the existing flood image
        Uri imageUri = Uri.parse(
                "android.resource://"
                        + appContext.getPackageName()
                        + "/"
                        + R.drawable.flood_test
        );

        Log.d(TAG, "Test URI created: " + imageUri);

        // Decode and process the URI on a background thread
        new Thread(() -> {

            try {
                HazardClassifier classifier =
                        new HazardClassifier();

                long startTime =
                        android.os.SystemClock.elapsedRealtime();

                ListenableFuture<HazardClassifier.ClassificationResult>
                        response = classifier.classifyImage(
                        appContext,
                        imageUri
                );

                Futures.addCallback(
                        response,
                        new FutureCallback<HazardClassifier.ClassificationResult>() {

                            @Override
                            public void onSuccess(
                                    HazardClassifier.ClassificationResult result) {

                                long elapsedTime =
                                        android.os.SystemClock.elapsedRealtime()
                                                - startTime;

                                if (result == null) {
                                    Log.e(TAG, "URI TEST FAILED: Empty result");
                                    return;
                                }

                                Log.d(TAG, "Hazard Type: "
                                        + result.getHazardType());

                                Log.d(TAG, "Severity: "
                                        + result.getSeverity());

                                Log.d(TAG, "Reason: "
                                        + result.getReason());

                                Log.d(TAG, "Response Time: "
                                        + elapsedTime + " ms");

                                if ("Flood".equals(result.getHazardType())
                                        && !"Unknown".equals(result.getSeverity())) {

                                    Log.d(TAG, "URI TEST PASSED");

                                } else {

                                    Log.e(TAG, "URI TEST FAILED: Unexpected result");
                                }
                            }

                            @Override
                            public void onFailure(Throwable error) {

                                Log.e(TAG, "URI TEST FAILED", error);
                            }
                        },
                        MoreExecutors.directExecutor()
                );

            } catch (Exception error) {

                Log.e(TAG, "URI TEST FAILED: Initialization error", error);
            }

        }).start();
    }
    // Test invalid image inputs
    public static void runInvalidInputTest(Context context) {

        Log.d(TAG, "Starting invalid input test suite");

        Context appContext = context.getApplicationContext();

        new Thread(() -> {

            try {
                HazardClassifier classifier =
                        new HazardClassifier();

                AtomicInteger completed = new AtomicInteger(0);
                AtomicInteger passed = new AtomicInteger(0);

                // Test 1: Null Bitmap
                verifyFailure(
                        "Null Bitmap",
                        classifier.classifyImage((Bitmap) null),
                        IllegalArgumentException.class,
                        completed,
                        passed
                );

                // Test 2: Recycled Bitmap
                Bitmap recycledBitmap = Bitmap.createBitmap(
                        10,
                        10,
                        Bitmap.Config.ARGB_8888
                );

                recycledBitmap.recycle();

                verifyFailure(
                        "Recycled Bitmap",
                        classifier.classifyImage(recycledBitmap),
                        IllegalArgumentException.class,
                        completed,
                        passed
                );

                // Create a valid resource URI
                Uri validUri = Uri.parse(
                        "android.resource://"
                                + appContext.getPackageName()
                                + "/"
                                + R.drawable.flood_test
                );

                // Test 3: Null Context
                verifyFailure(
                        "Null Context",
                        classifier.classifyImage(null, validUri),
                        IllegalArgumentException.class,
                        completed,
                        passed
                );

                // Test 4: Null URI
                verifyFailure(
                        "Null URI",
                        classifier.classifyImage(appContext, null),
                        IllegalArgumentException.class,
                        completed,
                        passed
                );

                // Test 5: Nonexistent image file
                File missingFile = new File(
                        appContext.getCacheDir(),
                        "missing_" + java.util.UUID.randomUUID() + ".jpg"
                );

                Uri invalidUri = Uri.fromFile(missingFile);

                verifyFailure(
                        "Invalid URI",
                        classifier.classifyImage(
                                appContext,
                                invalidUri
                        ),
                        IOException.class,
                        completed,
                        passed
                );

            } catch (Exception error) {

                Log.e(TAG,
                        "INVALID INPUT TEST SUITE FAILED",
                        error);
            }

        }).start();
    }

    // Verify that invalid input produces the expected error
    private static void verifyFailure(
            String testName,
            ListenableFuture<HazardClassifier.ClassificationResult> future,
            Class<? extends Throwable> expectedError,
            AtomicInteger completed,
            AtomicInteger passed) {

        Futures.addCallback(
                future,
                new FutureCallback<HazardClassifier.ClassificationResult>() {

                    @Override
                    public void onSuccess(
                            HazardClassifier.ClassificationResult result) {

                        Log.e(TAG,
                                "TEST FAILED: " + testName
                                        + " - Expected an exception");

                        printSummary();
                    }

                    @Override
                    public void onFailure(Throwable error) {

                        if (expectedError.isInstance(error)) {

                            passed.incrementAndGet();

                            Log.d(TAG,
                                    "TEST PASSED: " + testName);

                            Log.d(TAG,
                                    "Handled Error: "
                                            + error.getClass().getSimpleName());

                        } else {

                            Log.e(TAG,
                                    "TEST FAILED: " + testName,
                                    error);
                        }

                        printSummary();
                    }

                    private void printSummary() {

                        if (completed.incrementAndGet() == 5) {

                            Log.d(TAG, "============================");
                            Log.d(TAG, "INVALID INPUT TESTS COMPLETED");
                            Log.d(TAG, "Total Tests: 5");
                            Log.d(TAG, "Passed: " + passed.get());
                            Log.d(TAG, "Failed: " + (5 - passed.get()));

                            if (passed.get() == 5) {

                                Log.d(TAG,
                                        "ALL INVALID INPUT TESTS PASSED");

                            } else {

                                Log.e(TAG,
                                        "SOME INVALID INPUT TESTS FAILED");
                            }

                            Log.d(TAG, "============================");
                        }
                    }
                },
                MoreExecutors.directExecutor()
        );
    }
}
