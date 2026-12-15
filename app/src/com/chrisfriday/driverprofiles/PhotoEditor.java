package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.CropMath;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Profile;

import java.io.IOException;

/**
 * Moves and zooms a driver's photo on the car's own screen (tap the photo on the edit page). It works on the kept original, so nothing is lost by moving it again
 * and again; a photo saved before originals were kept starts from the photo itself. The circle shows what the avatar will show. Drag to move, pinch or the two
 * buttons to zoom, Centre to start over.
 */
final class PhotoEditor {
    private PhotoEditor() {}

    /** @param onSaved runs after the new framing is saved (the caller saves the profile and redraws) */
    static void show(final Activity act, final Profile p, final Runnable onSaved) {
        final Bitmap src = Photos.loadSource(act, p);
        if (src == null) { Toast.makeText(act, Lang.t("photo.edit.none"), Toast.LENGTH_SHORT).show(); return; }
        final CropView view = new CropView(act, src, p.photoCx, p.photoCy, p.photoZoom);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Kit.dp(act, 28), Kit.dp(act, 8), Kit.dp(act, 28), Kit.dp(act, 22));   // room under the buttons for their shadows: the scroll view clips to its content
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.addView(view, new LinearLayout.LayoutParams(Kit.dp(act, 320), Kit.dp(act, 320)));
        TextView hint = Kit.text(act, Lang.t("photo.edit.hint"), 16, Colors.SUB, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Kit.dp(act, 12), 0, Kit.dp(act, 8));
        col.addView(hint, new LinearLayout.LayoutParams(Kit.dp(act, 320), -2));
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        TextView out = Controls.small(act, ButtonSpec.Role.SECONDARY, "−", v -> view.zoomBy(1 / 1.25f));
        out.setContentDescription(Lang.t("photo.edit.zoomout"));
        TextView in = Controls.small(act, ButtonSpec.Role.SECONDARY, "+", v -> view.zoomBy(1.25f));
        in.setContentDescription(Lang.t("photo.edit.zoomin"));
        TextView centre = Controls.small(act, ButtonSpec.Role.SECONDARY, Lang.t("photo.edit.centre"), v -> view.centre());
        row.addView(out);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-2, -2);
        ip.setMarginStart(Kit.dp(act, 10));
        row.addView(in, ip);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.setMarginStart(Kit.dp(act, 10));
        row.addView(centre, cp);
        col.addView(row);

        android.widget.ScrollView sv = new android.widget.ScrollView(act);   // a short screen scrolls the dialog rather than squeezing the picture
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.addView(col);
        final AlertDialog d = new AlertDialog.Builder(act, R.style.AppDialog)
                .setTitle(Lang.t("photo.edit.title")).setView(sv)
                .setPositiveButton(Lang.t("common.save"), (dlg, w) -> {
                    try {
                        Photos.recrop(act, p, view.cx, view.cy, view.zoom);
                        onSaved.run();
                    } catch (IOException e) { Toast.makeText(act, Lang.sentence(e.getMessage()), Toast.LENGTH_LONG).show(); }
                    view.release();
                })
                .setNegativeButton(Lang.t("common.cancel"), (dlg, w) -> view.release())
                .setOnCancelListener(dlg -> view.release()).create();
        d.show();
        Kit.styleDialog(act, d);
    }

    /** The picture under a circle, moved by a finger and zoomed by two. Keeps the framing as CropMath's centre and zoom. */
    static final class CropView extends View {
        private Bitmap src;
        float cx, cy, zoom;
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), dim = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path hole = new Path();
        private final ScaleGestureDetector scale;
        private float lastX, lastY;
        private int pointer = -1;

        CropView(Context c, Bitmap src, float cx, float cy, float zoom) {
            super(c);
            this.src = src;
            this.zoom = CropMath.zoom(zoom);
            float[] k = CropMath.recentre(src.getWidth(), src.getHeight(), cx, cy, this.zoom);
            this.cx = k[0]; this.cy = k[1];
            dim.setColor(0x73000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(0xE6FFFFFF);
            ring.setStrokeWidth(Kit.dp(c, 2));
            scale = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) { zoomBy(d.getScaleFactor()); return true; }
            });
            setContentDescription(Lang.t("photo.edit.view"));
        }

        void release() { if (src != null) { src.recycle(); src = null; } }

        void zoomBy(float f) { setZoom(zoom * f); }

        void setZoom(float z) {
            if (src == null) return;
            zoom = CropMath.zoom(z);
            float[] k = CropMath.recentre(src.getWidth(), src.getHeight(), cx, cy, zoom);
            cx = k[0]; cy = k[1];
            invalidate();
        }

        void centre() { cx = 0.5f; cy = 0.5f; setZoom(1f); }

        @Override protected void onDraw(Canvas canvas) {
            if (src == null) return;
            int s = Math.min(getWidth(), getHeight());
            int[] r = CropMath.square(src.getWidth(), src.getHeight(), cx, cy, zoom);
            canvas.drawBitmap(src, new Rect(r[0], r[1], r[0] + r[2], r[1] + r[2]), new Rect(0, 0, s, s), pic);
            hole.reset();
            hole.setFillType(Path.FillType.EVEN_ODD);
            hole.addRect(0, 0, s, s, Path.Direction.CW);
            hole.addCircle(s / 2f, s / 2f, s / 2f - 1, Path.Direction.CW);
            canvas.drawPath(hole, dim);
            canvas.drawCircle(s / 2f, s / 2f, s / 2f - 1, ring);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (src == null) return false;
            scale.onTouchEvent(e);
            getParent().requestDisallowInterceptTouchEvent(true);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pointer = e.getPointerId(0); lastX = e.getX(); lastY = e.getY();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP: {   // the finger that drags may change: carry on from wherever it is now
                    int i = e.getActionIndex();
                    int keep = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getPointerId(i) == pointer ? (i == 0 ? 1 : 0) : e.findPointerIndex(pointer);
                    if (keep < 0 || keep >= e.getPointerCount()) keep = 0;
                    pointer = e.getPointerId(keep); lastX = e.getX(keep); lastY = e.getY(keep);
                    break;
                }
                case MotionEvent.ACTION_MOVE:
                    if (!scale.isInProgress()) {
                        int i = e.findPointerIndex(pointer);
                        if (i >= 0) {
                            int s = Math.min(getWidth(), getHeight());
                            int[] r = CropMath.square(src.getWidth(), src.getHeight(), cx, cy, zoom);
                            float k = r[2] / (float) s;   // original pixels per screen pixel
                            float[] n = CropMath.pan(src.getWidth(), src.getHeight(), cx, cy, zoom, -(e.getX(i) - lastX) * k, -(e.getY(i) - lastY) * k);
                            cx = n[0]; cy = n[1];
                            lastX = e.getX(i); lastY = e.getY(i);
                            invalidate();
                        }
                    } else { lastX = e.getX(); lastY = e.getY(); }
                    break;
                default:
            }
            return true;
        }
    }
}
