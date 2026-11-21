package org.leeko.intervaltimer.counter;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.leeko.intervaltimer.TimerStats;
import org.leeko.intervaltimer.Workout;


public abstract class BaseTimer implements ICounter {

    // States
    public static final int WARMUP = 1;
    public static final int WORK = 2;
    public static final int REST = 3;
    //public static final int COUNTDOWN = 4;
    public static final int MANUAL_REST = 5;
    public static final int OVER = 6;
    public boolean restIsOn;
    public boolean paused;
    public boolean warmupIsOn;
    public int seconds;

    public int minutes;
    public int currentRound;
    public int elapsedSeconds;
    public Workout iSet;
    public ITickerInterface listener;
    //public static final int PAUSED = 7;
    int currentState;


    TimerStats timerStats;


    boolean timerOn = false;

    // Ticks once per second on the main thread. Scheduled against a fixed
    // elapsedRealtime() anchor rather than just posting "1000ms from now"
    // each time, so per-tick overhead can't accumulate into drift over a
    // long workout - each tick corrects for however late it actually ran.
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long nextTickAt;

    // When Android freezes the app in the background (or the phone sleeps), the missed
    // ticks all run at once afterwards so the time is right again. A tick that runs this
    // late is one of those: it still counts, but its alerts are skipped (isSilent()),
    // otherwise every missed beep and vibration would fire within a second.
    private static final long CATCH_UP_THRESHOLD_MS = 2000;
    private boolean catchingUp;

    // Set while a skip button moves the counter to another phase: no alerts for that either.
    private boolean skipping;

    // Previous goes back a whole phase only within this many seconds of the phase start;
    // later it restarts the current phase (like the back button of a music player).
    static final int PREVIOUS_GRACE_SECONDS = 2;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!timerOn) {
                return;
            }

            if (!paused) {
                catchingUp = SystemClock.elapsedRealtime() - nextTickAt >= CATCH_UP_THRESHOLD_MS;
                tick();
                catchingUp = false;
                nextTickAt += 1000;
            } else {
                // Keep the anchor at "now" while paused, so resuming doesn't
                // fire a burst of catch-up ticks for time spent paused.
                nextTickAt = SystemClock.elapsedRealtime() + 1000;
            }

            long delay = Math.max(0, nextTickAt - SystemClock.elapsedRealtime());
            handler.postDelayed(this, delay);
        }
    };


    public void startRounds(Workout aSet, ITickerInterface aListener) {
        listener = aListener;
        iSet = aSet;
        paused = false;

        timerOn = true;
        startTimer();
        tick();

        nextTickAt = SystemClock.elapsedRealtime() + 1000;
        handler.postDelayed(tickRunnable, 1000);
    }


    // Package-private so the unit tests can drive the counter one second at a time.
    void tick() {

        // The Heart
        if (seconds <= 0 && minutes <= 0) {
            changeTimerState();
        }
        if (seconds < 0) {
            minutes--;
            seconds = 59;
        }

        if (timerStats == null) {
            timerStats = new TimerStats();
        }

        timerStats.setValues(minutes, seconds, currentRound, iSet.getRoundAmount(), getRemainingSeconds(), getElapsedSeconds(), getTotalSeconds());
        listener.notifyTick();

        if (listener.getCountdown() > 0) {
            if (minutes == 0 && seconds <= listener.getCountdown() && seconds >= 1) {
                //setState(COUNTDOWN);
                listener.notifyCountDownBeep();
            }
        }

        seconds--;
        elapsedSeconds++;
    }

    public void stopTimer() {
        timerOn = false;
        handler.removeCallbacks(tickRunnable);
    }

    public void pauseTimer() {
        paused = true;
    }

    public void resumeTimer() {
        paused = false;
    }


    private void startTimer() {

        // Does the workout have a warmup period?
        if (iSet.getWarmupMin() + iSet.getWarmupSec() > 0) {
            minutes = iSet.getWarmupMin();
            seconds = iSet.getWarmupSec();
            setState(WARMUP);
            warmupIsOn = true;
        } // If not, go straight to the work
        else {
            minutes = iSet.getWorkMin();
            seconds = iSet.getWorkSec();
            setState(WORK);
        }

        currentRound = 1;
        elapsedSeconds = 0;
        restIsOn = false;
    }


    // return time elapsed of the workout in seconds
    int getElapsedSeconds() {
        return elapsedSeconds;
    }

    // return the total time of the workout in seconds
    int getTotalSeconds() {
        int totalWork = iSet.getWorkInSec() * iSet.getRoundAmount();
        int totalRest = iSet.getRestInSec() * (iSet.getRoundAmount() - 1);

        return totalRest + totalWork + iSet.getWarmupInSec();
    }

    // return time remaining in seconds
    int getRemainingSeconds() {
        return getTotalSeconds() - getElapsedSeconds();
    }

    // For subclasses to handle
    public abstract void changeTimerState();

    // For view
    public int getState() {

        /*

        // If manual rest is on  forget the whole pause shenanigans
        if (currentState == MANUAL_REST) {
            return currentState;
        }

        if (paused) {
            return PAUSED;
        } */

        return currentState;
    }

    protected void setState(int aState) {
        currentState = aState;
        listener.notifyState();
    }

    public TimerStats getTime() {

        return timerStats;
    }

    @Override
    public boolean isPaused() {
        return paused;
    }

    @Override
    public boolean isSilent() {
        return catchingUp || skipping;
    }


    // ---- Skip buttons ----
    //
    // Each tick reports its values first and only then steps the fields on, so between
    // ticks elapsedSeconds is one ahead of what the screen shows. A skip sets the fields
    // up for the new spot and runs one tick right away, so the screen shows it at once,
    // and then starts the second over so the next tick comes a full second later.

    @Override
    public void skipNext() {
        if (currentState == OVER) {
            return;
        }
        skipping = true;
        try {
            if (currentState == MANUAL_REST) {
                // Same as tapping START: the next round begins.
                resumeTimer();
            } else {
                // Run the phase out: the tick sees 0:00 and changes the phase, exactly as
                // when the time runs out by itself (including DONE and manual rests).
                elapsedSeconds = phaseStart(currentState, currentRound) + phaseLength(currentState);
                minutes = 0;
                seconds = 0;
            }
            tick();
        } finally {
            skipping = false;
        }
        restartClock();
    }

    @Override
    public void skipPrevious() {
        int state = currentState;
        int round = currentRound;
        int intoPhase = (elapsedSeconds - 1) - phaseStart(state, round);

        int toState;
        int toRound;
        if (state == OVER) {
            toState = WORK;                 // the last round again
            toRound = round;
        } else if (state == MANUAL_REST) {
            toState = WORK;                 // the round that just ended
            toRound = round - 1;
        } else if (intoPhase > PREVIOUS_GRACE_SECONDS) {
            toState = state;                // restart this phase
            toRound = round;
        } else if (state == REST) {
            toState = WORK;
            toRound = round - 1;
        } else if (state == WORK && round > 1) {
            toState = timedRestSeconds() > 0 ? REST : WORK;
            toRound = timedRestSeconds() > 0 ? round : round - 1;
        } else if (state == WORK && iSet.getWarmupInSec() > 0) {
            toState = WARMUP;
            toRound = 1;
        } else {
            toState = state;                // the first phase: just restart it
            toRound = round;
        }

        // DONE and a manual rest are waits the user did not choose: the phase gone back
        // to runs. A pause the user chose stays.
        if (state == OVER || state == MANUAL_REST) {
            paused = false;
        }
        goToPhaseStart(toState, toRound);
    }

    private void goToPhaseStart(int state, int round) {
        skipping = true;
        try {
            warmupIsOn = state == WARMUP;
            restIsOn = state == REST;
            currentRound = round;
            int length = phaseLength(state);
            minutes = length / 60;
            seconds = length % 60;
            elapsedSeconds = phaseStart(state, round);
            timerOn = true;
            setState(state);
            tick();
        } finally {
            skipping = false;
        }
        restartClock();
    }

    private void restartClock() {
        handler.removeCallbacks(tickRunnable);
        if (!timerOn) {
            return;     // DONE
        }
        nextTickAt = SystemClock.elapsedRealtime() + 1000;
        handler.postDelayed(tickRunnable, 1000);
    }

    /** Rest that is counted down (and counted in the elapsed time): none with manual rest. */
    private int timedRestSeconds() {
        return iSet.getManual() ? 0 : iSet.getRestInSec();
    }

    private int phaseLength(int state) {
        switch (state) {
            case WARMUP:
                return iSet.getWarmupInSec();
            case WORK:
                return iSet.getWorkInSec();
            case REST:
                return iSet.getRestInSec();
            default:
                return 0;
        }
    }

    /**
     * The elapsed time at which a phase starts. During a rest the counter is already on
     * the round that comes after it, so {@code round} is that next round.
     */
    int phaseStart(int state, int round) {
        int warmup = iSet.getWarmupInSec();
        int work = iSet.getWorkInSec();
        int rest = timedRestSeconds();
        switch (state) {
            case WARMUP:
                return 0;
            case WORK:
                return warmup + (round - 1) * (work + rest);
            case REST:
                return warmup + (round - 1) * work + (round - 2) * rest;
            case MANUAL_REST:
                return warmup + (round - 1) * work;
            default:
                return getTotalSeconds();
        }
    }

}

