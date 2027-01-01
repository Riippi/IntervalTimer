package org.leeko.intervaltimer;

import android.content.Context;

public class Utils
{




	public static int[] splitTime(int time)
	{
		int[] split = {0,0}; 

		if (time < 10)
		{
			split[0] = 0;
			split[1] = time;
		}
		else
		{
			split[0] = time / 10;
			split[1] = time - split[0] * 10;
		}

		return split;
	}


	public static int combineTime(int one, int two)
	{
		return one * 10 + two;
	}







	/**
	 * Converts time that is in seconds to string formatted for the timer view
	 * @param seconds
	 * @return  String for example 06:33
	 */    
	public static String secondsToString(int seconds)
	{
		int remainMins = seconds / 60;
		String str = "";
		str += remainMins;

		int secs = seconds - (remainMins * 60);

		str += ":";

		if (secs < 10)
		{
			str += "0";
		}

		str += secs;

		return str;
	}


    /**
     * The big timer digits: "2:05", but only the seconds ("42", "8") under a minute, so they
     * can be drawn much bigger.
     */
    public static String phaseSecondsToString(int seconds) {
        return seconds < 60 ? String.valueOf(Math.max(0, seconds)) : secondsToString(seconds);
    }


    /**
     * Makes a string out of integer values with zero padding. Format "02:05".
     *
     * @param min
     * @param sec
     * @return
     */
    public static String intsToStringPadAll(int min, int sec) {

        String part1 = "" + min;
        if (min < 10) {
            part1 = "0" + part1;
        }

        String part2 = "" + sec;
        if (sec < 10) {
            part2 = "0" + part2;
        }

        return part1 + ":" + part2;

    }


    /** Preference key for "lock the timer view to portrait". */
    public static final String PREF_LOCK_PORTRAIT = "lock_portrait";

    /** Setting: a tap anywhere on the timer does what the big button does. */
    public static final String PREF_TAP_TO_PAUSE = "tap_to_pause";

    /**
     * True on tablets/foldables (smallest width 600dp or more). Android 16 ignores
     * orientation locks for apps targeting API 36 on those screens, so the portrait
     * lock setting is hidden there instead of being a switch that does nothing.
     */
    public static boolean isLargeScreen(Context context) {
        return context.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    /** "0:10 rest", "no rest" or "manual rest", for the one-line summary of a workout. */
    public static String restSummary(Context context, Workout workout) {
        if (workout.getManual()) {
            return context.getString(R.string.meta_rest_manual);
        }
        if (workout.getRestInSec() == 0) {
            return context.getString(R.string.meta_rest_none);
        }
        return context.getString(R.string.meta_rest, secondsToString(workout.getRestInSec()));
    }
}
