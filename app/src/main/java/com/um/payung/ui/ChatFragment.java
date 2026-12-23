package com.um.payung.ui;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import com.um.payung.HazardStore;
import com.um.payung.R;
import com.um.payung.UmAccount;
import com.um.payung.ai.SafetyChatbotEngine;
import com.um.payung.models.HazardReport;

import org.json.JSONException;

import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

public class ChatFragment extends Fragment {
    private final Handler main = new Handler(Looper.getMainLooper());
    private ListenableFuture<String> pending;
    private SafetyChatbotEngine engine;
    private int requestId;

    public ChatFragment() {
        super(R.layout.fragment_chat);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        EditText question = view.findViewById(R.id.chat_question);
        TextView answer = view.findViewById(R.id.chat_answer);
        TextView prompt = view.findViewById(R.id.chat_prompt_text);
        Button ask = view.findViewById(R.id.chat_ask);
        View replyCard = view.findViewById(R.id.chat_reply_card);
        view.findViewById(R.id.chat_storm).setOnClickListener(button -> question.setText(R.string.payung_chat_storm_q));
        view.findViewById(R.id.chat_haze).setOnClickListener(button -> question.setText(R.string.payung_chat_haze_q));
        view.findViewById(R.id.chat_live_example).setOnClickListener(button -> question.setText(R.string.chat_live_example_question));
        if (!UmAccount.isVerified(FirebaseAuth.getInstance().getCurrentUser())) {
            replyCard.setVisibility(View.VISIBLE);
            answer.setText(R.string.account_required);
            ask.setEnabled(false);
            return;
        }

        ask.setOnClickListener(button -> {
            String message = question.getText().toString().trim();
            if (message.isEmpty()) return;
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (!UmAccount.isVerified(user)) return;
            int request = ++requestId;
            ask.setEnabled(false);
            prompt.setText(message);
            view.findViewById(R.id.chat_prompt_card).setVisibility(View.VISIBLE);
            replyCard.setVisibility(View.VISIBLE);
            question.setText("");
            answer.setText(R.string.chat_waiting);
            Consumer<String> complete = response -> {
                if (request != requestId || getView() != view) return;
                requestId++;
                main.removeCallbacksAndMessages(null);
                FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
                answer.setText(UmAccount.isVerified(current) && user.getUid().equals(current.getUid())
                        ? response : getString(R.string.account_required));
                ask.setEnabled(true);
            };

            String priority = SafetyChatbotEngine.priorityResponse(message);
            if (priority != null) {
                complete.accept(priority);
                return;
            }
            CampusHazardLookup.Question lookup = CampusHazardLookup.parse(message);
            if (lookup.live) {
                answer.setText(R.string.chat_live_checking);
                checkVerifiedReports(view, request, lookup, complete);
            } else if (lookup.floodAdvice) {
                complete.accept(getString(R.string.chat_flood_guidance));
            } else {
                askForGuidance(view, message, complete);
            }
        });
    }

    private void checkVerifiedReports(View view, int request, CampusHazardLookup.Question question,
                                      Consumer<String> complete) {
        Context context = view.getContext();
        String unavailable = withFloodGuidance(context, question, context.getString(R.string.chat_live_unavailable));
        main.postDelayed(() -> complete.accept(unavailable), 12_000);
        new Thread(() -> {
            List<CampusBasemap.Place> places;
            try {
                CampusBasemap map = CampusBasemap.load(context.getApplicationContext());
                places = CampusHazardLookup.places(question, map);
            } catch (IOException | JSONException error) {
                main.post(() -> complete.accept(unavailable));
                return;
            }
            main.post(() -> {
                if (request != requestId || getView() != view) return;
                if (places.size() > 1 || (places.isEmpty() && !CampusHazardLookup.asksForCampus(question))) {
                    complete.accept(withFloodGuidance(context, question, context.getString(R.string.chat_live_place_needed)));
                    return;
                }
                CampusBasemap.Place place = places.isEmpty() ? null : places.get(0);
                new HazardStore(FirebaseFirestore.getInstance()).activeHazards().get(Source.SERVER)
                        .addOnCompleteListener(result -> {
                            if (request != requestId || getView() != view) return;
                            if (!result.isSuccessful() || result.getResult().getMetadata().isFromCache()
                                    || result.getResult().getMetadata().hasPendingWrites()) {
                                complete.accept(unavailable);
                                return;
                            }
                            String status = CampusHazardLookup.answer(context, question, place,
                                    result.getResult().toObjects(HazardReport.class), new Date());
                            complete.accept(withFloodGuidance(context, question, status));
                        });
            });
        }, "safety-assistant-campus-lookup").start();
    }

    private static String withFloodGuidance(Context context, CampusHazardLookup.Question question, String status) {
        return question.floodAdvice ? status + "\n\n" + context.getString(R.string.chat_flood_guidance) : status;
    }

    private void askForGuidance(View view, String question, Consumer<String> complete) {
        try {
            if (engine == null) engine = new SafetyChatbotEngine(view.getContext().getApplicationContext());
        } catch (IOException | RuntimeException error) {
            complete.accept(view.getContext().getString(R.string.chat_unavailable));
            return;
        }
        pending = engine.sendMessage(question);
        Futures.addCallback(pending, new FutureCallback<String>() {
            @Override
            public void onSuccess(String response) {
                complete.accept(response == null ? view.getContext().getString(R.string.chat_unavailable)
                        : response.replace("**", ""));
            }

            @Override
            public void onFailure(@NonNull Throwable error) {
                complete.accept(view.getContext().getString(R.string.chat_unavailable));
            }
        }, ContextCompat.getMainExecutor(view.getContext()));
    }

    @Override
    public void onDestroyView() {
        requestId++;
        main.removeCallbacksAndMessages(null);
        if (pending != null) pending.cancel(true);
        pending = null;
        super.onDestroyView();
    }
}
