package com.duvitech.tello;

import android.content.Context;
import android.util.AttributeSet;
import android.view.SurfaceView;

/** SurfaceView that fits a fixed-aspect video inside its parent, letterboxed. */
public class AspectSurfaceView extends SurfaceView {
    public static final int VIDEO_WIDTH = 960;
    public static final int VIDEO_HEIGHT = 720;

    public AspectSurfaceView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int maxW = MeasureSpec.getSize(widthSpec);
        int maxH = MeasureSpec.getSize(heightSpec);
        int w = maxW;
        int h = maxW * VIDEO_HEIGHT / VIDEO_WIDTH;
        if (h > maxH) {
            h = maxH;
            w = maxH * VIDEO_WIDTH / VIDEO_HEIGHT;
        }
        setMeasuredDimension(w, h);
    }
}
