package org.leeko.intervaltimer;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import androidx.preference.PreferenceManager;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.leeko.intervaltimer.counter.BaseTimer;
import org.leeko.intervaltimer.view.FitTextView;
import org.leeko.intervaltimer.view.SegmentedProgressView;

/**
 * The running-workout screen. The whole window takes the color of the current phase
 * (yellow warm-up, green work, red rest, light grey when done) and the digits are as
 * big as the screen allows. The counters in counter/ keep time; AppController calls
 * {@link #switchState()} when the phase changes and {@link #updateView()} every second,
 * and both just redraw from the counter's current state.
 */
public class TimerActivity extends Activity {

    private static final long COLOR_ANIMATION_MS = 350;
    // The design says 0.45, which is only 2.4:1 against the red rest color; 0.6 keeps
    // the digits clearly dimmed while staying readable (3:1 or better on every phase).
    private static final float PAUSED_DIGITS_ALPHA = 0.6f;
    // A skip sweeps the digits and the progress bar to the new time instead of jumping.
    // Short, so the buttons still feel instant; eases out (cubic) so it lands softly.
    private static final long SWEEP_MS = 380;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final float DIGITS_LETTER_SPACING = -0.05f;   // as in the layouts
    private static final float TOTALS_LABEL_SCALE = 0.62f;

    private TextView workoutName;
    private View root;
    private TextView phaseLabel;
    private TextView roundText;
    private FitTextView digits;
    private TextView nextText;
    private TextView pausedPill;
    private View totalsRow;           // portrait only
    private FitTextView elapsedText;  // portrait only
    private FitTextView remainingText;
    private Button restartButton;
    private TextView pauseLabel;
    private ImageView pauseIcon;      // portrait only
    private View pauseButton;
    private View previousButton;
    private View nextButton;
    private SegmentedProgressView progressBar;

    private boolean tapToPause;       // setting: a tap anywhere works as the big button

    private PhasePlan plan;
    private boolean rendered;
    private int targetColor;
    private int displayedColor;
    private ValueAnimator colorAnimator;
    private int lastProgressPercent = -1;

    // The skip sweep: the elapsed time on screen moves from sweepFrom to the counter's real
    // elapsed time. The real time is read on every frame, so ticks during it just move the end.
    private ValueAnimator sweepAnimator;
    private float sweepFrom;

    // OnBackInvokedCallback on Android 13+, kept as Object so older devices never load the class.
    private Object backCallback;

    private static TimerActivity instance;

    public static TimerActivity getInstance() {
        return instance;
    }


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Android is rebuilding this screen (savedInstanceState is only null when START
        // opened it). If the workout is gone too, the whole app was killed in the
        // background: the workout only lived in memory, so go back to the main screen
        // rather than run some other workout.
        boolean rebuilt = savedInstanceState != null;
        if (rebuilt && !AppController.getInstance().hasTimer()) {
            finish();
            return;
        }

        // Optional setting: keep the timer upright even if the phone is rotated.
        // Requested before inflating so the portrait layout is the one that loads.
        if (!Utils.isLargeScreen(this)
                && PreferenceManager.getDefaultSharedPreferences(this)
                        .getBoolean(Utils.PREF_LOCK_PORTRAIT, false)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }

        setContentView(R.layout.activity_timer);
        EdgeToEdgeHelper.applySystemBarPadding(this);

        instance = this;
        tapToPause = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(Utils.PREF_TAP_TO_PAUSE, false);

        // The phase colors are all light, so the status and navigation bar icons stay dark.
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(true);
        bars.setAppearanceLightNavigationBars(true);

        bindViews();
        registerBackHandler();

        // Start the timer. It calls back into switchState()/updateView() right away.
        // Not when the screen is only rebuilt (font size, dark mode, split screen...):
        // the workout is still running then, and starting it again would restart it from zero.
        if (!rebuilt) {
            AppController.getInstance().startTimer();
        }
        render();

        // Keep the screen on
        if (AppController.blockScrensaver) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        stopSweep();
        if (backCallback != null && Build.VERSION.SDK_INT >= 33) {
            BackApi33.unregister(this, backCallback);
            backCallback = null;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation: swap in the portrait or landscape layout and fill it again.
        setContentView(R.layout.activity_timer);
        bindViews();
        lastProgressPercent = -1;
        render();
    }


    private void bindViews() {
        root = findViewById(R.id.timerRoot);
        workoutName = (TextView) findViewById(R.id.workoutName);
        phaseLabel = (TextView) findViewById(R.id.phaseLabel);
        roundText = (TextView) findViewById(R.id.roundText);
        digits = (FitTextView) findViewById(R.id.digits);
        nextText = (TextView) findViewById(R.id.nextText);
        pausedPill = (TextView) findViewById(R.id.pausedPill);
        totalsRow = findViewById(R.id.totalsRow);
        elapsedText = (FitTextView) findViewById(R.id.elapsedText);
        remainingText = (FitTextView) findViewById(R.id.remainingText);
        restartButton = (Button) findViewById(R.id.restartButton);
        pauseLabel = (TextView) findViewById(R.id.pauseLabel);
        pauseIcon = (ImageView) findViewById(R.id.pauseIcon);
        pauseButton = findViewById(R.id.pauseButton);
        previousButton = findViewById(R.id.previousButton);
        nextButton = findViewById(R.id.nextButton);
        progressBar = (SegmentedProgressView) findViewById(R.id.progressBar);
        if (plan != null) {
            // After a rotation this is a brand new view that has not seen the plan yet.
            progressBar.setPlan(plan);
        }

        if (workoutName != null) {
            workoutName.setTypeface(Fonts.inter(this, 600));
        }
        phaseLabel.setTypeface(Fonts.spaceGrotesk(this, 700));
        if (phaseLabel instanceof FitTextView) {
            // Its height follows the text, so only the width may limit the size: otherwise
            // WORK would stay as small as WARM-UP had to be on a narrow screen.
            ((FitTextView) phaseLabel).setFitHeight(false);
        }
        roundText.setTypeface(Fonts.inter(this, 600));
        digits.setTypeface(Fonts.spaceGrotesk(this, 700));
        // The digits are only 0.55 of the font's line height; the rest is air around them.
        digits.setHeightFactor(0.66f);
        nextText.setTypeface(Fonts.inter(this, 500));
        pausedPill.setTypeface(Fonts.inter(this, 700));
        remainingText.setTypeface(Fonts.spaceGrotesk(this, 600));
        pauseLabel.setTypeface(Fonts.spaceGrotesk(this, 700));
        remainingText.setFitHeight(false);
        restartButton.setTypeface(Fonts.inter(this, 600));
        if (elapsedText != null) {
            elapsedText.setTypeface(Fonts.spaceGrotesk(this, 600));
            elapsedText.setFitHeight(false);
        }

        // At a very large system text size these would push the digits and buttons out.
        capTextScale(pausedPill, 1.3f);
        if (isLandscapeLayout()) {
            ((FitTextView) nextText).setFitHeight(false);
            capTextScale(phaseLabel, 1.2f);
            capTextScale(roundText, 1.3f);
            capTextScale(nextText, 1.3f);
            capTextScale(remainingText, 1.3f);
            capTextScale(restartButton, 1.3f);
        }

        // TalkBack: announce phase changes, and describe the pill as a button.
        ViewCompat.setAccessibilityLiveRegion(phaseLabel, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        ViewCompat.setAccessibilityDelegate(pauseButton, new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });

        // With "Tap screen to pause" on, a tap anywhere does what the big button does, except
        // on DONE, where it would close the screen. render() turns this on and off. Screen
        // readers use the button itself, so the whole screen is not one to them.
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (AppController.getInstance().getTimerState() != BaseTimer.OVER) {
                    buttonAction();
                }
            }
        });
        ViewCompat.setImportantForAccessibility(root, ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);

        restartButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppController.getInstance().startTimer();
                render();
            }
        });
        pauseButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                buttonAction();
            }
        });
        previousButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skip(false);
            }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skip(true);
            }
        });
        findViewById(R.id.endButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestExit();
            }
        });
    }


    /** The landscape layout has no elapsed time. */
    private boolean isLandscapeLayout() {
        return elapsedText == null;
    }

    /** Follow the system text size, but only up to maxScale times the normal size. */
    private void capTextScale(TextView view, float maxScale) {
        float scale = getResources().getConfiguration().fontScale;
        if (scale <= maxScale) {
            return;
        }
        float px = view.getTextSize() * maxScale / scale;
        if (view instanceof FitTextView) {
            ((FitTextView) view).setMaxTextSizePx(px);
        } else {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        }
    }


    /** Called by AppController when the phase changes. */
    public void switchState() {
        render();
    }

    /** Called by AppController every second. */
    public void updateView() {
        render();
    }


    /** Redraws the whole screen from the counter's current state. */
    private void render() {
        Workout workout = AppController.getWorkout();
        if (workout == null || phaseLabel == null) {
            return;
        }
        if (plan == null) {
            plan = PhasePlan.build(workout.getWarmupInSec(), workout.getWorkInSec(),
                    workout.getRestInSec(), workout.getRoundAmount(), workout.getManual());
            progressBar.setPlan(plan);
        }

        AppController app = AppController.getInstance();
        int state = app.getTimerState();
        TimerStats stats = app.getTimerTime();
        boolean paused = app.isTimerPaused();

        boolean over = state == BaseTimer.OVER;
        boolean manualWait = state == BaseTimer.MANUAL_REST;
        boolean showPaused = paused && !manualWait && !over;

        int rounds = workout.getRoundAmount();   // 0 = unlimited
        int round = stats != null ? stats.round : 1;
        int elapsed = stats != null ? stats.elapsed : 0;

        // During a skip sweep the digits, the bar and the totals show a time on its way
        // to the real one; everything else (color, words, buttons) is already the new phase.
        int shownElapsed = elapsed;
        boolean sweeping = false;
        if (sweepAnimator != null) {
            shownElapsed = Math.round(swept(elapsed));
            sweeping = shownElapsed != elapsed;
        }

        // Phase: color + word (the word matters for people who can't tell red from green)
        int colorRes;
        int labelRes;
        switch (state) {
            case BaseTimer.WORK:
                colorRes = R.color.phase_work;
                labelRes = R.string.state_work;
                break;
            case BaseTimer.REST:
            case BaseTimer.MANUAL_REST:
                colorRes = R.color.phase_rest;
                labelRes = R.string.state_rest;
                break;
            case BaseTimer.OVER:
                colorRes = R.color.phase_done;
                labelRes = R.string.state_done;
                break;
            default:
                colorRes = R.color.phase_warmup;
                labelRes = R.string.state_warmup;
                break;
        }
        showColor(ContextCompat.getColor(this, colorRes), rendered);
        rendered = true;
        phaseLabel.setText(labelRes);

        if (workoutName != null) {
            workoutName.setText(workout.getName());
        }
        roundText.setText(roundLine(state, rounds, round));

        // The big digits: time left in this phase. The tight letter spacing is for digits only,
        // in READY? it would make the letters touch.
        boolean showReady = manualWait && !sweeping;
        digits.setLetterSpacing(showReady ? 0f : DIGITS_LETTER_SPACING);
        if (sweeping) {
            digits.setText(Utils.phaseSecondsToString(plan.secondsLeft(shownElapsed)));
        } else if (over) {
            digits.setText(Utils.secondsToString(stats != null ? stats.total : 0));
        } else if (showReady) {
            digits.setText(R.string.ready_prompt);
        } else if (stats != null) {
            digits.setText(Utils.phaseSecondsToString(stats.min * 60 + stats.sec));
        } else {
            digits.setText(Utils.phaseSecondsToString(0));
        }
        digits.setAlpha(showPaused ? PAUSED_DIGITS_ALPHA : 1f);
        pausedPill.setVisibility(showPaused ? View.VISIBLE : View.GONE);

        nextText.setText(nextLine(state, elapsed, round));
        root.setClickable(tapToPause && !over);

        // Progress bar and the two totals
        progressBar.setElapsedSeconds(over && !sweeping ? plan.totalSeconds() + 1 : shownElapsed);
        if (!plan.isUnlimited() && plan.totalSeconds() > 0) {
            int percent = Math.min(100, (over ? plan.totalSeconds() : elapsed) * 100 / plan.totalSeconds());
            if (percent != lastProgressPercent) {
                lastProgressPercent = percent;
                progressBar.setContentDescription(
                        getString(R.string.cd_workout_progress_percent, percent));
            }
        }
        if (elapsedText != null) {
            elapsedText.setText(withLabel(shownElapsed, R.string.label_elapsed));
        }
        int remaining = stats != null ? stats.remain : 0;
        if (sweeping) {
            remaining = Math.max(0, remaining + elapsed - shownElapsed);
        }
        remainingText.setText(withLabel(remaining, R.string.label_remaining));

        // Unlimited rounds have no time left to show. When the workout is done the totals
        // say nothing new, and the restart button takes their place.
        if (totalsRow != null) {
            totalsRow.setVisibility(over ? View.GONE : View.VISIBLE);
            remainingText.setVisibility(rounds == 0 ? View.INVISIBLE : View.VISIBLE);
        } else {
            remainingText.setVisibility(over ? View.GONE : rounds == 0 ? View.INVISIBLE : View.VISIBLE);
        }
        restartButton.setVisibility(over ? View.VISIBLE : View.GONE);

        // Nothing comes after DONE; Previous still goes back to the last round.
        nextButton.setEnabled(!over);
        nextButton.setAlpha(over ? DISABLED_ALPHA : 1f);

        // The pill: what tapping it will do
        int pauseLabelRes;
        int pauseIconRes = R.drawable.ic_play;
        if (over) {
            pauseLabelRes = R.string.button_finish;
        } else if (manualWait) {
            pauseLabelRes = R.string.start_button;
        } else if (paused) {
            pauseLabelRes = R.string.button_resume;
        } else {
            pauseLabelRes = R.string.button_pause;
            pauseIconRes = R.drawable.ic_pause;
        }
        pauseLabel.setText(pauseLabelRes);
        if (pauseIcon != null) {
            pauseIcon.setImageResource(pauseIconRes);
            pauseIcon.setVisibility(over ? View.GONE : View.VISIBLE);
        }
    }

    /** "0:50 left", with the word smaller and in the text font. */
    private CharSequence withLabel(int seconds, int labelRes) {
        SpannableStringBuilder text = new SpannableStringBuilder(Utils.secondsToString(seconds));
        int start = text.length();
        text.append(' ').append(getString(labelRes));
        text.setSpan(new LabelSpan(Fonts.inter(this, 500),
                        ContextCompat.getColor(this, R.color.on_phase_secondary)),
                start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private static final class LabelSpan extends MetricAffectingSpan {
        private final Typeface typeface;
        private final int color;

        LabelSpan(Typeface typeface, int color) {
            this.typeface = typeface;
            this.color = color;
        }

        @Override
        public void updateMeasureState(TextPaint paint) {
            paint.setTypeface(typeface);
            paint.setTextSize(paint.getTextSize() * TOTALS_LABEL_SCALE);
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            updateMeasureState(paint);
            paint.setColor(color);
        }
    }

    private String roundLine(int state, int rounds, int round) {
        boolean unlimited = rounds == 0;
        switch (state) {
            case BaseTimer.WORK:
                return unlimited
                        ? getString(R.string.round_unlimited, round)
                        : getString(R.string.round_of, round, rounds);
            case BaseTimer.REST:
            case BaseTimer.MANUAL_REST:
                // The counter has already moved on to the next round during a rest.
                return unlimited
                        ? getString(R.string.round_unlimited_done, round - 1)
                        : getString(R.string.round_of_done, round - 1, rounds);
            case BaseTimer.OVER:
                return getResources().getQuantityString(R.plurals.rounds_complete, rounds, rounds);
            default:
                return unlimited
                        ? getString(R.string.get_ready)
                        : getResources().getQuantityString(R.plurals.get_ready_rounds, rounds, rounds);
        }
    }

    private String nextLine(int state, int elapsed, int round) {
        if (state == BaseTimer.OVER) {
            return getString(R.string.total_time);   // what the digits show
        }
        if (state == BaseTimer.MANUAL_REST) {
            if (!tapToPause) {
                return getString(R.string.press_start_for_round, round);
            }
            return getString(isLandscapeLayout()
                    ? R.string.tap_to_start_round_short : R.string.tap_to_start_round, round);
        }

        int index = plan.locate(elapsed);
        if (index >= plan.count()) {
            return "";
        }
        int next = plan.next(index);

        // With manual rest the rests are not in the plan: after each work phase comes a
        // rest that waits for START, except after the very last one.
        if (plan.isManualRest() && plan.kind(index) == PhasePlan.WORK) {
            return getString(next == -1 ? R.string.last_one : R.string.next_rest_manual);
        }
        if (next == -1) {
            return getString(R.string.last_one);
        }

        String time = Utils.secondsToString(plan.seconds(next));
        if (plan.kind(next) == PhasePlan.REST) {
            return getString(R.string.next_rest, time);
        }
        return getString(R.string.next_work, time);
    }


    /** Fades the whole window to the new phase color. */
    private void showColor(int color, boolean animate) {
        if (color == targetColor && displayedColor != 0) {
            return;
        }
        targetColor = color;
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        if (!animate || displayedColor == 0) {
            applyColor(color);
            return;
        }
        colorAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), displayedColor, color);
        colorAnimator.setDuration(COLOR_ANIMATION_MS);
        colorAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                applyColor((Integer) animation.getAnimatedValue());
            }
        });
        colorAnimator.start();
    }

    @SuppressWarnings("deprecation")
    private void applyColor(int color) {
        displayedColor = color;
        getWindow().getDecorView().setBackgroundColor(color);
        if (Build.VERSION.SDK_INT < 35) {
            // From Android 15 the bars are transparent and the window shows through;
            // before that they have to be colored by hand.
            getWindow().setStatusBarColor(color);
            getWindow().setNavigationBarColor(color);
        }
    }


    private void buttonAction() {
        AppController app = AppController.getInstance();
        int state = app.getTimerState();

        if (state == BaseTimer.OVER) {
            goBack();
            return;
        }
        if (state == BaseTimer.MANUAL_REST) {
            AppController.resumeTimer();
        } else if (app.isTimerPaused()) {
            AppController.resumeTimer();
        } else {
            app.pauseTimer();
        }

        render();
    }


    /** Previous / next phase. The counter jumps at once; the screen sweeps after it. */
    private void skip(boolean forward) {
        AppController app = AppController.getInstance();
        float from = shownElapsedNow();
        if (forward) {
            app.skipNext();
        } else {
            app.skipPrevious();
        }
        startSweep(from);
    }

    /** The elapsed time the screen shows right now, part way through a sweep or not. */
    private float shownElapsedNow() {
        TimerStats stats = AppController.getInstance().getTimerTime();
        int elapsed = stats != null ? stats.elapsed : 0;
        return sweepAnimator != null ? swept(elapsed) : elapsed;
    }

    /** Where the sweep is now on its way from sweepFrom to the real elapsed time. */
    private float swept(int elapsed) {
        return sweepFrom + (elapsed - sweepFrom) * sweepAnimator.getAnimatedFraction();
    }

    private void startSweep(float from) {
        stopSweep();
        sweepFrom = from;
        // With animations turned off in the system settings, ValueAnimator ends at once.
        final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(SWEEP_MS);
        animator.setInterpolator(new DecelerateInterpolator(1.5f));   // cubic ease-out
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                render();
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (sweepAnimator == animator) {
                    sweepAnimator = null;
                    render();
                }
            }
        });
        sweepAnimator = animator;
        animator.start();
        render();
    }

    private void stopSweep() {
        if (sweepAnimator != null) {
            ValueAnimator animator = sweepAnimator;
            sweepAnimator = null;
            animator.cancel();
        }
    }


    /**
     * Ends the workout. A finished workout just closes; a running one is paused and the
     * user is asked first, and Cancel puts it back the way it was.
     */
    private void requestExit() {
        final AppController app = AppController.getInstance();
        int state = app.getTimerState();

        if (state == BaseTimer.OVER) {
            goBack();
            return;
        }

        // Only resume afterwards if it was really running: not if the user had already
        // paused it, and not while a manual rest waits (resuming would start the next round).
        final boolean resumeOnCancel = !app.isTimerPaused() && state != BaseTimer.MANUAL_REST;

        app.pauseTimer();
        render();

        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.exit_workout_confirm)
                .setCancelable(false)
                .setPositiveButton(R.string.exit_workout_end, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dialog, int id) {
                        goBack();
                    }
                })
                .setNegativeButton(R.string.exit_workout_keep, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dialog, int id) {
                        if (resumeOnCancel) {
                            AppController.resumeTimer();
                        }
                        render();
                    }
                })
                .show();
    }

    public void goBack() {
        finish();
    }


    // Back button. Android 13+ ignores onBackPressed() once the app opts in to the
    // predictive back gesture, and Android 16 opts apps targeting API 36 in by default,
    // so a callback is registered there. Older versions still call onBackPressed().
    // Lint asks for AndroidX's OnBackPressedDispatcher instead, but this is a plain
    // Activity, and the two paths below already cover every Android version.
    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        requestExit();
    }

    private void registerBackHandler() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = BackApi33.register(this);
        }
    }

    @RequiresApi(33)
    private static final class BackApi33 {
        static Object register(final TimerActivity activity) {
            OnBackInvokedCallback callback = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    activity.requestExit();
                }
            };
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return callback;
        }

        static void unregister(TimerActivity activity, Object callback) {
            activity.getOnBackInvokedDispatcher()
                    .unregisterOnBackInvokedCallback((OnBackInvokedCallback) callback);
        }
    }

}
