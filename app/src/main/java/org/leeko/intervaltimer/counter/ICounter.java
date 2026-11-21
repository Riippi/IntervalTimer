package org.leeko.intervaltimer.counter;

import org.leeko.intervaltimer.TimerStats;
import org.leeko.intervaltimer.Workout;

public interface ICounter {
	
	
	
	void startRounds(Workout aSet, ITickerInterface aListener);
	
	void stopTimer();

	void pauseTimer();

	void resumeTimer();

    int getState();

    TimerStats getTime();

    boolean isPaused();

    /**
     * True while the counter reports something that should make no sound or vibration:
     * a tick replayed late (after the app was frozen), or a skip to another phase.
     */
    boolean isSilent();

    /** Ends the current phase now and starts the next one, as if its time had run out. */
    void skipNext();

    /**
     * Goes back to the start of the current phase, or to the start of the phase before it
     * when the current one is only a moment old. From DONE, goes back to the last phase.
     */
    void skipPrevious();

}
	

