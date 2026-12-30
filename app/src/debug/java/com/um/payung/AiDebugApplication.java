package com.um.payung;

import android.app.Application;
import android.util.Log;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;

public class AiDebugApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();

        Log.d("AI_SETUP", "AiDebugApplication started");

        // Initialize Firebase
        FirebaseApp.initializeApp(this);

        // Use App Check Debug Provider
        FirebaseAppCheck appCheck =
                FirebaseAppCheck.getInstance();

        appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
        );

        // Verify App Check configuration
        appCheck.getAppCheckToken(false)
                .addOnSuccessListener(result -> {

                    Log.d("AI_SETUP", "App Check token obtained");

                    // Phase 1 tests
                    // GeminiTest.runTest();
                    // GeminiVisionTest.runTest(this);

                    // Phase 2 hazard classification tests
                    // HazardClassifierTest.runTest(this);
                    // HazardClassifierTest.runUriTest(this);
                    // HazardClassifierTest.runInvalidInputTest(this);

                    // Phase 2 safety chatbot tests
                    // SafetyChatbotEngineTest.runTest(this);
                    // SafetyChatbotEngineTest.runGuardrailTest(this);
                    // SafetyChatbotEngineTest.runMultilingualTest(this);
                    // SafetyChatbotEngineTest.runInvalidInputTest(this);
                    // SafetyChatbotEngineTest.runExceptionHandlingTest();
                    // SafetyChatbotEngineTest.runSafetyBoundaryTest(this);
                    // SafetyChatbotEngineTest.runFinalRegressionTest(this);

                })
                .addOnFailureListener(error ->
                        Log.e("AI_SETUP",
                                "App Check verification failed",
                                error));

    }
}