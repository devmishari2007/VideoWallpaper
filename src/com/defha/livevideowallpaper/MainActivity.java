package com.defha.livevideowallpaper;

/**
 * Arabic RTL UI, calm iOS-inspired style. Three top tabs only —
 * الرئيسية | القفل | الثيمات. Each wallpaper tab is a fully
 * independent page (preview, media, display, effects, sound, speed,
 * auto-switch, freeze); nothing chosen in one tab touches the other.
 * Preview sound is opt-in per tab and respects that tab's sound
 * switch; only the visible tab can be audible, with transient audio
 * focus, stopping when the app leaves the foreground.
 *
 * 3.5: no trial buttons, permission buttons disappear once granted,
 * floating-button customisation (transparency/size/glyph/haptics),
 * vector icons instead of emoji. Parts of this file still carry
 * decompiler-style names from the 3.3 recovery; sections touched in
 * 3.4/3.5 use clean names.
 */

import android.app.Activity;
import android.app.Dialog;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.os.Parcelable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import com.defha.livevideowallpaper.AnimatedSlider;
import com.defha.livevideowallpaper.Effects;
import com.defha.livevideowallpaper.NotificationStore;
import com.defha.livevideowallpaper.OverlayDrawer;
import com.defha.livevideowallpaper.Prefs;
import com.defha.livevideowallpaper.StatusBarOverlayService;
import com.defha.livevideowallpaper.ThemeNotificationListener;
import com.defha.livevideowallpaper.VideoWallpaperService;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity
extends Activity {
    private static final int REQ_PICK = 42;
    private static final int TAB_HOME = 0;
    private static final int TAB_LOCK = 1;
    private static final int TAB_THEMES = 2;
    private static final int BG = -855305;
    private static final int CARD = -1;
    private static final int LABEL = -16777216;
    private static final int SECONDARY = -7434605;
    private static final int SEPARATOR = -1710614;
    private static final int BLUE = -16745729;
    private static final int BLUE_TINT = -1379329;
    private static final int GREEN = -13318311;
    private static final int RED = -50384;
    private static final int RED_TINT = -4885;
    private static final int SEG_BG = -1842200;
    private static final int SEG_TEXT = -12829629;
    private int currentTab = 0;
    private boolean foreground = false;
    private boolean updatingUi = false;
    private String pickingSlot = "home";
    private Segmented topTabs;
    private ScrollView scrollView;
    private SlotPage homePage;
    private SlotPage lockPage;
    private LinearLayout themesPage;
    private final List<View> notifThemeRows = new ArrayList<View>();
    private final List<View> notifThemeChecks = new ArrayList<View>();
    private final List<View> soundThemeRows = new ArrayList<View>();
    private final List<View> soundThemeChecks = new ArrayList<View>();
    private final List<View> notifPreviewCards = new ArrayList<View>();
    private final List<Integer> notifPreviewCardThemes = new ArrayList<Integer>();
    private TextView notifAccessStatus;
    private Button notifAccessButton;
    private Switch statusRowSwitch;
    private Switch overlayBarSwitch;
    private TextView overlayBarStatus;
    private Switch shadeSwitch;
    private TextView shadeStatus;
    private Switch floatSwitch;
    private TextView floatStatus;
    private Button floatShowButton;
    private Button overlayPermButton;
    private Button writePermButton;
    private AnimatedSlider floatTransparencySlider;
    private AnimatedSlider floatSizeSlider;
    private Segmented floatIconSeg;
    private Switch floatVibrateSwitch;
    private Switch lockClockSwitch;
    private AnimatedSlider notifTransparencySlider;
    private final NotificationStore.Listener storeListener = () -> this.runOnUiThread(() -> {
        if (this.currentTab == 2) {
            this.refreshThemeChecks();
        }
    });
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean focusHeld = false;
    private boolean focusLost = false;
    private final float[] speeds = new float[]{0.5f, 1.0f, 1.5f};
    private final int[] autoOptions = new int[]{0, 1, 5, 15, 60};
    private final AudioManager.OnAudioFocusChangeListener focusListener = n -> {
        if (n == 1) {
            this.focusLost = false;
            this.focusHeld = true;
            SlotPage slotPage = this.currentSlotPage();
            if (slotPage != null) {
                this.applyPreviewAudio(slotPage);
            }
        } else {
            SlotPage slotPage;
            this.focusLost = true;
            if (n == -1) {
                this.focusHeld = false;
            }
            if ((slotPage = this.currentSlotPage()) != null) {
                this.mutePreview(slotPage);
            }
        }
    };

    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        Prefs.ensureMigrated((Context)this);
        this.audioManager = (AudioManager)this.getSystemService("audio");
        this.getWindow().getDecorView().setLayoutDirection(1);
        this.setContentView(this.buildUi());
        NotificationStore.addListener(this.storeListener);
        StatusBarOverlayService.startIfEnabled((Context)this);
        if (getIntent() != null
                && getIntent().getBooleanExtra("open_themes", false)) {
            selectTab(TAB_THEMES);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null
                && intent.getBooleanExtra("open_themes", false)) {
            selectTab(TAB_THEMES);
        }
    }

    protected void onResume() {
        super.onResume();
        this.foreground = true;
        StatusBarOverlayService.startIfEnabled((Context)this);
        this.refreshCurrentPage();
        if (this.currentTab == 2) {
            this.refreshThemeChecks();
        }
    }

    protected void onDestroy() {
        NotificationStore.removeListener(this.storeListener);
        super.onDestroy();
    }

    protected void onPause() {
        this.foreground = false;
        this.releaseAllPreviews();
        super.onPause();
    }

    private SlotPage currentSlotPage() {
        if (this.currentTab == 0) {
            return this.homePage;
        }
        if (this.currentTab == 1) {
            return this.lockPage;
        }
        return null;
    }

    private SlotPage pageFor(String string) {
        return "lock".equals(string) ? this.lockPage : this.homePage;
    }

    private static String slotName(String string) {
        return "lock".equals(string) ? "شاشة القفل" : "الشاشة الرئيسية";
    }

    private int dp(int n) {
        return (int)((float)n * this.getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int n, int n2) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(n);
        gradientDrawable.setCornerRadius((float)this.dp(n2));
        return gradientDrawable;
    }

    private TextView text(String string, float f, int n, boolean bl) {
        TextView textView = new TextView((Context)this);
        textView.setText((CharSequence)string);
        textView.setTextSize(f);
        textView.setTextColor(n);
        if (bl) {
            textView.setTypeface(Typeface.DEFAULT_BOLD);
        }
        textView.setLineSpacing(0.0f, 1.3f);
        return textView;
    }

    private LinearLayout.LayoutParams lp(int n, int n2, int n3) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(n, n2);
        layoutParams.topMargin = this.dp(n3);
        return layoutParams;
    }

    private TextView sectionHeader(String string) {
        TextView textView = this.text(string, 13.0f, -7434605, false);
        textView.setPadding(this.dp(4), 0, this.dp(4), 0);
        textView.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 26));
        return textView;
    }

    /**
     * Long explanations folded behind a tappable "تفاصيل" line, so
     * the pages stay short and calm (3.4 cleanup).
     */
    private View detailsBlock(String body) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        TextView toggle = text("تفاصيل", 13, BLUE, true);
        toggle.setPadding(dp(4), dp(8), dp(4), dp(4));
        TextView bodyView = text(body, 12.5f, SECONDARY, false);
        bodyView.setPadding(dp(4), 0, dp(4), dp(4));
        bodyView.setVisibility(View.GONE);
        toggle.setOnClickListener(v -> {
            boolean show = bodyView.getVisibility() != View.VISIBLE;
            bodyView.setVisibility(show ? View.VISIBLE : View.GONE);
            toggle.setText(show ? "إخفاء التفاصيل" : "تفاصيل");
        });
        block.addView(toggle);
        block.addView(bodyView);
        return block;
    }

    /** One switch row: title + one-line subtitle + switch. */
    private View switchRow(String title, String subtitle, Switch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(title, 16, LABEL, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            texts.addView(text(subtitle, 12.5f, SECONDARY, false));
        }
        row.addView(texts);
        sw.setContentDescription(title);
        row.addView(sw);
        return row;
    }

    private LinearLayout card() {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setBackground((Drawable)this.rounded(-1, 24));
        linearLayout.setElevation((float)this.dp(1));
        linearLayout.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 8));
        return linearLayout;
    }

    private View separator(int n) {
        View view = new View((Context)this);
        view.setBackgroundColor(-1710614);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, Math.max(1, this.dp(1) / 2));
        layoutParams.setMarginStart(this.dp(n));
        view.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
        return view;
    }

    private Button capsuleButton(String string, int n, int n2, boolean bl) {
        Button button = new Button((Context)this);
        button.setText((CharSequence)string);
        button.setTextSize(16.0f);
        button.setTextColor(n2);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setBackground((Drawable)this.rounded(n, 27));
        if (bl) {
            button.setElevation((float)this.dp(3));
        }
        button.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(54), 12));
        return button;
    }

    private Switch iosSwitch() {
        Switch switch_ = new Switch((Context)this);
        switch_.setShowText(false);
        int[][] nArrayArray = new int[][]{{0x10100A0}, new int[0]};
        switch_.setTrackTintList(new ColorStateList((int[][])nArrayArray, new int[]{-13318311, -1447446}));
        switch_.setThumbTintList(new ColorStateList((int[][])nArrayArray, new int[]{-1, -1}));
        return switch_;
    }

    private View buildUi() {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(-855305);
        linearLayout.setPadding(this.dp(16), this.dp(20), this.dp(16), 0);
        linearLayout.addView((View)this.text("خلفية فيديو حية", 30.0f, -16777216, true));
        TextView textView = this.text("كل شاشة مستقلة — عدّل تبويبًا ولن يتغيّر الآخر.", 14.0f, -7434605, false);
        textView.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 4));
        linearLayout.addView((View)textView);
        this.topTabs = new Segmented(new String[]{"الرئيسية", "القفل", "الثيمات"}, 44, this::selectTab);
        this.topTabs.container.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(44), 16));
        linearLayout.addView((View)this.topTabs.container);
        this.scrollView = new ScrollView((Context)this);
        this.scrollView.setBackgroundColor(-855305);
        this.scrollView.setFillViewport(true);
        this.scrollView.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, 0, 1.0f));
        FrameLayout frameLayout = new FrameLayout((Context)this);
        this.homePage = this.buildSlotPage("home");
        this.lockPage = this.buildSlotPage("lock");
        this.themesPage = this.buildThemesPage();
        this.lockPage.root.setVisibility(8);
        this.themesPage.setVisibility(8);
        frameLayout.addView((View)this.homePage.root);
        frameLayout.addView((View)this.lockPage.root);
        frameLayout.addView((View)this.themesPage);
        this.scrollView.addView((View)frameLayout);
        linearLayout.addView((View)this.scrollView);
        this.topTabs.setSelected(0);
        return linearLayout;
    }

    private void selectTab(int n) {
        if (n == this.currentTab) {
            return;
        }
        this.releaseAllPreviews();
        this.currentTab = n;
        this.homePage.root.setVisibility(n == 0 ? 0 : 8);
        this.lockPage.root.setVisibility(n == 1 ? 0 : 8);
        this.themesPage.setVisibility(n == 2 ? 0 : 8);
        SlotPage slotPage = this.currentSlotPage();
        if (slotPage != null) {
            slotPage.root.bringToFront();
        } else {
            this.themesPage.bringToFront();
        }
        if (this.scrollView != null) {
            this.scrollView.scrollTo(0, 0);
        }
        this.refreshCurrentPage();
        this.playThemeTone();
    }

    private void refreshCurrentPage() {
        SlotPage slotPage = this.currentSlotPage();
        if (slotPage != null) {
            this.refreshSlotPage(slotPage);
        } else {
            this.releaseAllPreviews();
            this.refreshThemeChecks();
        }
    }

    private SlotPage buildSlotPage(String string) {
        SlotPage slotPage = new SlotPage(string);
        boolean bl = "lock".equals(string);
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(0, this.dp(6), 0, this.dp(36));
        slotPage.root = linearLayout;
        slotPage.previewFrame = new FrameLayout((Context)this);
        slotPage.previewFrame.setBackground((Drawable)this.rounded(-14935010, 24));
        slotPage.previewFrame.setElevation((float)this.dp(2));
        slotPage.previewFrame.setClipToOutline(true);
        slotPage.previewFrame.setOutlineProvider(new ViewOutlineProvider(){

            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), (float)MainActivity.this.dp(24));
            }
        });
        slotPage.previewFrame.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(330), 14));
        slotPage.blurImage = new ImageView((Context)this);
        slotPage.blurImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        slotPage.blurImage.setVisibility(8);
        slotPage.previewFrame.addView((View)slotPage.blurImage, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        slotPage.blurDim = new View((Context)this);
        slotPage.blurDim.setBackgroundColor(0x59000000);
        slotPage.blurDim.setVisibility(8);
        slotPage.previewFrame.addView(slotPage.blurDim, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        slotPage.video = new VideoView((Context)this);
        slotPage.video.setVisibility(4);
        slotPage.video.setOnPreparedListener(mediaPlayer -> {
            if (this.currentSlotPage() != slotPage || !this.foreground || slotPage.loadingPath == null || !slotPage.loadingPath.equals(slotPage.video.getTag())) {
                try {
                    mediaPlayer.stop();
                }
                catch (Exception exception) {
                    // empty catch block
                }
                return;
            }
            slotPage.player = mediaPlayer;
            mediaPlayer.setLooping(true);
            if (mediaPlayer.getVideoWidth() > 0) {
                slotPage.mediaW = mediaPlayer.getVideoWidth();
                slotPage.mediaH = mediaPlayer.getVideoHeight();
            }
            slotPage.video.setVisibility(0);
            slotPage.thumb.setVisibility(8);
            this.applyPreviewLayout(slotPage);
            this.applyPreviewEffects(slotPage);
            try {
                slotPage.video.start();
            }
            catch (Exception exception) {
                // empty catch block
            }
            this.applyPreviewAudio(slotPage);
        });
        slotPage.video.setOnErrorListener((mediaPlayer, n, n2) -> true);
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(-1, -1);
        layoutParams.gravity = 17;
        slotPage.previewFrame.addView((View)slotPage.video, (ViewGroup.LayoutParams)layoutParams);
        slotPage.image = new ImageView((Context)this);
        slotPage.image.setVisibility(8);
        FrameLayout.LayoutParams layoutParams2 = new FrameLayout.LayoutParams(-1, -1);
        layoutParams2.gravity = 17;
        slotPage.previewFrame.addView((View)slotPage.image, (ViewGroup.LayoutParams)layoutParams2);
        slotPage.thumb = new ImageView((Context)this);
        slotPage.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        slotPage.thumb.setVisibility(8);
        slotPage.previewFrame.addView((View)slotPage.thumb, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        slotPage.dimOverlay = new View((Context)this);
        slotPage.dimOverlay.setVisibility(8);
        slotPage.previewFrame.addView(slotPage.dimOverlay, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        GradientDrawable gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{-10593050, -4236558, -39806});
        gradientDrawable.setCornerRadius((float)this.dp(24));
        slotPage.placeholder = this.text("لا وسائط بعد\nاختر فيديو أو صورة من «الوسائط» بالأسفل.", 15.0f, -1, false);
        slotPage.placeholder.setGravity(17);
        slotPage.placeholder.setBackground((Drawable)gradientDrawable);
        slotPage.placeholder.setPadding(this.dp(20), this.dp(20), this.dp(20), this.dp(20));
        slotPage.previewFrame.addView((View)slotPage.placeholder, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        slotPage.soundChip = this.text("", 12.0f, -1, true);
        slotPage.soundChip.setBackground((Drawable)this.rounded(0x66000000, 12));
        slotPage.soundChip.setPadding(this.dp(10), this.dp(4), this.dp(10), this.dp(4));
        FrameLayout.LayoutParams layoutParams3 = new FrameLayout.LayoutParams(-2, -2);
        layoutParams3.gravity = 0x800033;
        layoutParams3.setMargins(this.dp(12), this.dp(12), this.dp(12), this.dp(12));
        slotPage.previewFrame.addView((View)slotPage.soundChip, (ViewGroup.LayoutParams)layoutParams3);
        linearLayout.addView((View)slotPage.previewFrame);
        slotPage.pausedBadge = this.text("", 13.0f, -5091328, false);
        slotPage.pausedBadge.setGravity(17);
        slotPage.pausedBadge.setBackground((Drawable)this.rounded(-3355, 16));
        slotPage.pausedBadge.setPadding(this.dp(14), this.dp(10), this.dp(14), this.dp(10));
        slotPage.pausedBadge.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 12));
        slotPage.pausedBadge.setVisibility(8);
        linearLayout.addView((View)slotPage.pausedBadge);
        linearLayout.addView(this.buildTestSoundCapsule(slotPage));
        linearLayout.addView((View)this.sectionHeader("الوسائط"));
        LinearLayout linearLayout2 = this.card();
        linearLayout2.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(16));
        slotPage.playlistInfo = this.text("", 14.0f, -12829629, false);
        linearLayout2.addView((View)slotPage.playlistInfo);
        slotPage.pickButton = this.capsuleButton("اختيار فيديو أو صورة", -1379329, -16745729, false);
        slotPage.pickButton.setOnClickListener(view -> this.pickMedia(slotPage));
        linearLayout2.addView((View)slotPage.pickButton);
        slotPage.nextButton = this.capsuleButton("الوسائط التالية", -1379329, -16745729, false);
        slotPage.nextButton.setOnClickListener(view -> this.nextMedia(slotPage));
        linearLayout2.addView((View)slotPage.nextButton);
        slotPage.clearButton = this.capsuleButton(bl ? "مسح وسائط القفل" : "مسح وسائط الرئيسية", -4885, -50384, false);
        slotPage.clearButton.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(48), 10));
        slotPage.clearButton.setTextSize(15.0f);
        slotPage.clearButton.setOnClickListener(view -> this.clearSlot(slotPage));
        linearLayout2.addView((View)slotPage.clearButton);
        linearLayout.addView((View)linearLayout2);
        linearLayout.addView((View)this.sectionHeader("العرض"));
        LinearLayout linearLayout3 = this.card();
        slotPage.scaleSeg = new Segmented(new String[]{"ملء", "احتواء", "تمديد", "أصلي"}, 40, n -> {
            Prefs.get((Context)this).edit().putInt(Prefs.key(string, "scale"), n).apply();
            this.applyPreviewLayout(slotPage);
            this.applyPreviewAudio(slotPage);
            this.updateScaleNote(slotPage);
        });
        linearLayout3.addView(this.settingRow("وضع العرض", slotPage.scaleSeg));
        slotPage.scaleNote = this.text("", 13.0f, -7434605, false);
        slotPage.scaleNote.setPadding(this.dp(16), 0, this.dp(16), this.dp(14));
        linearLayout3.addView((View)slotPage.scaleNote);
        linearLayout.addView((View)linearLayout3);
        linearLayout.addView((View)this.sectionHeader("التأثيرات"));
        linearLayout.addView(this.buildEffectsCard(slotPage));
        linearLayout.addView((View)this.sectionHeader("الصوت والسرعة"));
        LinearLayout linearLayout4 = this.card();
        linearLayout4.addView(this.buildSoundRow(slotPage));
        linearLayout4.addView(this.separator(16));
        slotPage.speedSeg = new Segmented(new String[]{"0.5x", "1x", "1.5x"}, 40, n -> {
            Prefs.get((Context)this).edit().putFloat(Prefs.key(string, "speed"), this.speeds[n]).apply();
            this.applyPreviewAudio(slotPage);
        });
        linearLayout4.addView(this.settingRow("سرعة الفيديو", slotPage.speedSeg));
        linearLayout.addView((View)linearLayout4);
        linearLayout.addView((View)this.sectionHeader("التبديل التلقائي"));
        LinearLayout linearLayout5 = this.card();
        slotPage.autoSeg = new Segmented(new String[]{"إيقاف", "1 د", "5 د", "15 د", "60 د"}, 40, n -> Prefs.get((Context)this).edit().putInt(Prefs.key(string, "auto_min"), this.autoOptions[n]).putLong(Prefs.key(string, "last_switch"), System.currentTimeMillis()).apply());
        linearLayout5.addView(this.settingRow("تبديل الوسائط كل", slotPage.autoSeg));
        linearLayout.addView((View)linearLayout5);
        linearLayout.addView((View)this.sectionHeader("الإيماءات"));
        LinearLayout linearLayout6 = this.card();
        linearLayout6.addView(this.gestureRow("1.5ث", "ضغطة مطوّلة", "تجمّد الخلفية عند إطارها، وأخرى تستأنفها."));
        linearLayout6.addView(this.separator(70));
        linearLayout6.addView(this.gestureRow("0.8ث", "ضغطة مطوّلة بإصبعين", "بديل أسرع (0.8 ثانية) إن فتحت الأولى قائمة الهاتف."));
        linearLayout.addView((View)linearLayout6);
        linearLayout.addView((View)this.sectionHeader("تفعيل الخلفية"));
        LinearLayout linearLayout7 = this.card();
        linearLayout7.setPadding(this.dp(16), this.dp(12), this.dp(16), this.dp(12));
        slotPage.statusInfo = this.text("", 13.0f, -12829629, false);
        linearLayout7.addView((View)slotPage.statusInfo);
        linearLayout.addView((View)linearLayout7);
        Button button = this.capsuleButton("lock".equals(string) ? "تعيين خلفية القفل" : "تعيين خلفية الرئيسية", -16745729, -1, true);
        button.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(56), 16));
        String string2 = string;
        button.setOnClickListener(view -> this.setAsWallpaper(string2));
        linearLayout.addView((View)button);
        TextView how = text(
                "عند أول تعيين اختر «الشاشتان معًا» إن ظهر الخيار. "
                        + "بعدها تنطبق كل التغييرات تلقائيًا.",
                13, SECONDARY, false);
        how.setLayoutParams(lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 10));
        linearLayout.addView(how);
        linearLayout.addView(detailsBlock(
                "معاينة شاشة النظام تعرض وسائط هذا التبويب نفسه. "
                        + "إن طبّق هاتفك الخلفية على الشاشتين تلقائيًا "
                        + "فهذا يكفي. إعادة التعيين فقط لتغيير اختيار "
                        + "الشاشتين: اضغط الزر ثم «إعادة التعيين وإظهار "
                        + "خيار الشاشتين».\n"
                        + "ينقطع صوت الخلفية فورًا عند القفل أو دخول أي "
                        + "تطبيق، وتتوقف عند إطفاء الشاشة لتوفير "
                        + "البطارية. بعض الهواتف لا تشغّل خلفية حية على "
                        + "القفل؛ عندها تعمل الرئيسية فقط. بدون إنترنت "
                        + "وبدون إعلانات."));
        return slotPage;
    }

    private View settingRow(String string, Segmented segmented) {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(14));
        linearLayout.addView((View)this.text(string, 16.0f, -16777216, false));
        linearLayout.addView((View)segmented.container);
        return linearLayout;
    }

    private View gestureRow(String string, String string2, String string3) {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(14));
        TextView textView = this.text(string, string.length() > 2 ? 12.0f : 15.0f, -16745729, true);
        textView.setGravity(17);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setShape(1);
        gradientDrawable.setColor(-1379329);
        textView.setBackground((Drawable)gradientDrawable);
        textView.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(40), this.dp(40)));
        linearLayout.addView((View)textView);
        LinearLayout linearLayout2 = new LinearLayout((Context)this);
        linearLayout2.setOrientation(1);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams.setMarginStart(this.dp(14));
        linearLayout2.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
        linearLayout2.addView((View)this.text(string2, 16.0f, -16777216, true));
        TextView textView2 = this.text(string3, 13.0f, -7434605, false);
        textView2.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 2));
        linearLayout2.addView((View)textView2);
        linearLayout.addView((View)linearLayout2);
        return linearLayout;
    }

    private View buildEffectsCard(SlotPage slotPage) {
        LinearLayout linearLayout;
        LinearLayout linearLayout2 = this.card();
        linearLayout2.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(16));
        linearLayout2.addView((View)this.text("فلتر جاهز", 16.0f, -16777216, false));
        for (int i = 0; i < 2; ++i) {
            linearLayout = new LinearLayout((Context)this);
            linearLayout.setOrientation(0);
            linearLayout.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 10));
            for (int j = 0; j < 4; ++j) {
                int n = i * 4 + j;
                TextView textView = this.text(Effects.FILTER_NAMES[n], 13.0f, -12829629, false);
                textView.setGravity(17);
                textView.setPadding(this.dp(4), this.dp(10), this.dp(4), this.dp(10));
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
                if (j > 0) {
                    layoutParams.setMarginStart(this.dp(8));
                }
                textView.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
                textView.setOnClickListener(view -> {
                    Prefs.get((Context)this).edit().putInt(Prefs.key(slotPage.slot, "filter"), n).apply();
                    this.refreshFilterChips(slotPage);
                    this.applyPreviewEffects(slotPage);
                    this.playThemeTone();
                });
                slotPage.filterChips.add(textView);
                linearLayout.addView((View)textView);
            }
            linearLayout2.addView((View)linearLayout);
        }
        slotPage.brightnessSlider = this.effectSliderRow(linearLayout2, slotPage, "السطوع", "brightness", -100, 100, "");
        slotPage.contrastSlider = this.effectSliderRow(linearLayout2, slotPage, "التباين", "contrast", -100, 100, "");
        slotPage.saturationSlider = this.effectSliderRow(linearLayout2, slotPage, "التشبع", "saturation", -100, 100, "");
        slotPage.transparencySlider = this.effectSliderRow(linearLayout2, slotPage, "الشفافية", "transparency", 0, 100, "%");
        Button resetButton = this.capsuleButton("إعادة ضبط التأثيرات", -1379329, -16745729, false);
        resetButton.setTextSize(14.0f);
        resetButton.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(46), 12));
        resetButton.setOnClickListener(view -> {
            Prefs.get((Context)this).edit().putInt(Prefs.key(slotPage.slot, "filter"), 0).putInt(Prefs.key(slotPage.slot, "brightness"), 0).putInt(Prefs.key(slotPage.slot, "contrast"), 0).putInt(Prefs.key(slotPage.slot, "saturation"), 0).putInt(Prefs.key(slotPage.slot, "transparency"), 0).apply();
            this.refreshEffectsUi(slotPage);
            this.applyPreviewEffects(slotPage);
            this.playThemeTone();
        });
        linearLayout2.addView((View)resetButton);
        return linearLayout2;
    }

    private AnimatedSlider effectSliderRow(LinearLayout linearLayout, SlotPage slotPage, String string, String string2, int n2, int n3, String string3) {
        TextView textView = this.text(string, 15.0f, -16777216, false);
        textView.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 16));
        linearLayout.addView((View)textView);
        AnimatedSlider animatedSlider = new AnimatedSlider((Context)this, n2, n3, 0, string3);
        animatedSlider.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 2));
        animatedSlider.setListener((n, bl) -> {
            if (!bl || this.updatingUi) {
                return;
            }
            Prefs.get((Context)this).edit().putInt(Prefs.key(slotPage.slot, string2), n).apply();
            this.applyPreviewEffects(slotPage);
        });
        linearLayout.addView((View)animatedSlider);
        return animatedSlider;
    }

    private void refreshFilterChips(SlotPage slotPage) {
        int n = Prefs.getFilter((Context)this, slotPage.slot);
        for (int i = 0; i < slotPage.filterChips.size(); ++i) {
            TextView textView = slotPage.filterChips.get(i);
            boolean bl = i == n;
            textView.setBackground((Drawable)this.rounded(bl ? -16745729 : -1842200, 14));
            textView.setTextColor(bl ? -1 : -12829629);
            textView.setTypeface(bl ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void refreshEffectsUi(SlotPage slotPage) {
        this.refreshFilterChips(slotPage);
        if (slotPage.brightnessSlider != null) {
            slotPage.brightnessSlider.setValueSilently(Prefs.getBrightness((Context)this, slotPage.slot));
            slotPage.contrastSlider.setValueSilently(Prefs.getContrast((Context)this, slotPage.slot));
            slotPage.saturationSlider.setValueSilently(Prefs.getSaturation((Context)this, slotPage.slot));
            slotPage.transparencySlider.setValueSilently(Prefs.getTransparency((Context)this, slotPage.slot));
        }
    }

    private void applyPreviewEffects(SlotPage slotPage) {
        ColorMatrixColorFilter colorMatrixColorFilter = Effects.colorFilter((Context)this, slotPage.slot);
        slotPage.image.setColorFilter((ColorFilter)colorMatrixColorFilter);
        slotPage.blurImage.setColorFilter((ColorFilter)colorMatrixColorFilter);
        slotPage.thumb.setColorFilter((ColorFilter)colorMatrixColorFilter);
        int n = Prefs.dimAlphaFor(Prefs.getTransparency((Context)this, slotPage.slot));
        if (n > 0) {
            slotPage.dimOverlay.setBackgroundColor(Color.argb((int)n, (int)0, (int)0, (int)0));
            slotPage.dimOverlay.setVisibility(0);
        } else {
            slotPage.dimOverlay.setVisibility(8);
        }
        if (colorMatrixColorFilter != null) {
            Paint paint = new Paint();
            paint.setColorFilter((ColorFilter)colorMatrixColorFilter);
            slotPage.video.setLayerType(2, paint);
        } else {
            slotPage.video.setLayerType(0, null);
        }
    }

    private View buildSoundRow(SlotPage slotPage) {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(14));
        LinearLayout linearLayout2 = new LinearLayout((Context)this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        TextView textView = this.text("صوت الفيديو", 16.0f, -16777216, false);
        textView.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView((View)textView);
        slotPage.soundSwitch = this.iosSwitch();
        slotPage.soundSwitch.setOnCheckedChangeListener((compoundButton, bl) -> {
            if (this.updatingUi) {
                return;
            }
            Prefs.get((Context)this).edit().putBoolean(Prefs.key(slotPage.slot, "sound"), bl).apply();
            this.updateTestSoundUi(slotPage);
            this.applyPreviewAudio(slotPage);
        });
        linearLayout2.addView((View)slotPage.soundSwitch);
        linearLayout.addView((View)linearLayout2);
        slotPage.soundSubtitle = this.text("", 13.0f, -7434605, false);
        slotPage.soundSubtitle.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 4));
        linearLayout.addView((View)slotPage.soundSubtitle);
        return linearLayout;
    }

    private View buildTestSoundCapsule(SlotPage slotPage) {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setBackground((Drawable)this.rounded(-1, 26));
        linearLayout.setElevation((float)this.dp(1));
        linearLayout.setPadding(this.dp(16), this.dp(12), this.dp(16), this.dp(12));
        linearLayout.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 14));
        FrameLayout iconBox = new FrameLayout((Context)this);
        iconBox.setBackground((Drawable)this.rounded(-1379329, 14));
        iconBox.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(44), this.dp(44)));
        slotPage.testSoundIcon = new Icons.IconView((Context)this,
                Icons.VOLUME_OFF, -16745729);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                this.dp(24), this.dp(24));
        iconLp.gravity = 17;
        iconBox.addView((View)slotPage.testSoundIcon, iconLp);
        linearLayout.addView((View)iconBox);
        LinearLayout linearLayout2 = new LinearLayout((Context)this);
        linearLayout2.setOrientation(1);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams.setMarginStart(this.dp(12));
        linearLayout2.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
        linearLayout2.addView((View)this.text("تجربة الصوت", 16.0f, -16777216, true));
        slotPage.testSoundSubtitle = this.text("", 12.5f, -7434605, false);
        linearLayout2.addView((View)slotPage.testSoundSubtitle);
        linearLayout.addView((View)linearLayout2);
        slotPage.testSoundSwitch = this.iosSwitch();
        slotPage.testSoundSwitch.setOnCheckedChangeListener((compoundButton, bl) -> {
            if (this.updatingUi) {
                return;
            }
            Prefs.get((Context)this).edit().putBoolean(Prefs.key(slotPage.slot, "test_sound"), bl).apply();
            if (!bl) {
                this.mutePreview(slotPage);
                this.abandonPreviewFocus();
            }
            this.updateTestSoundUi(slotPage);
            this.applyPreviewAudio(slotPage);
            if (bl && !Prefs.getSound((Context)this, slotPage.slot)) {
                Toast.makeText((Context)this, (CharSequence)("صوت " + MainActivity.slotName(slotPage.slot) + " مسكّر من إعداداتها، فستبقى صامتة حتى تفعّله من قسم «الصوت والسرعة» في هذا التبويب"), (int)1).show();
            }
        });
        linearLayout.addView((View)slotPage.testSoundSwitch);
        return linearLayout;
    }

    private void updateTestSoundUi(SlotPage page) {
        boolean on = Prefs.isTestSoundOn(this, page.slot);
        boolean slotSound = Prefs.getSound(this, page.slot);
        page.testSoundIcon.setIcon(on && slotSound
                ? Icons.VOLUME : Icons.VOLUME_OFF);
        page.testSoundSubtitle.setText(!on
                ? "اسمع صوت المعاينة مباشرة"
                : slotSound ? "تسمع صوت المعاينة الآن"
                : "صوت هذه الشاشة مسكّر، فهي صامتة");
        page.soundChip.setText(slotSound
                ? "الصوت مفعّل" : "الصوت مسكّر");
    }

    private void updateScaleNote(SlotPage page) {
        int mode = Prefs.getScale(this, page.slot);
        String note;
        switch (mode) {
            case Prefs.SCALE_FIT:
                note = "كاملة دون قصّ، والفراغ نسخة ضبابية منها.";
                break;
            case Prefs.SCALE_STRETCH:
                note = "تُمدّد لتملأ الشاشة، وقد تتغيّر نسبتها.";
                break;
            case Prefs.SCALE_ORIGINAL:
                note = "بحجمها الأصلي في الوسط، وحولها نسخة ضبابية.";
                break;
            default:
                note = "تملأ الشاشة مع قصّ ما يزيد من أطرافها.";
                break;
        }
        page.scaleNote.setText(note);
    }

    private LinearLayout buildThemesPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(6), 0, dp(36));

        // 1) Control panel + floating button — the main event.
        root.addView(sectionHeader("لوحة التحكم"));
        LinearLayout panelCard = card();
        floatSwitch = iosSwitch();
        floatSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            onFloatToggled(checked);
        });
        panelCard.addView(switchRow("زر عائم للوحة التحكم",
                "انقره للفتح، اسحبه لأي مكان، وضغطة مطوّلة لقائمته.",
                floatSwitch));
        floatStatus = text("", 13, SEG_TEXT, false);
        floatStatus.setPadding(dp(16), 0, dp(16), dp(4));
        panelCard.addView(floatStatus);
        floatShowButton = capsuleButton("إظهار الزر العائم",
                BLUE_TINT, BLUE, false);
        floatShowButton.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46), 6));
        floatShowButton.setOnClickListener(v -> {
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_FLOAT_HIDDEN, false).apply();
            StatusBarOverlayService.startIfEnabled(this);
            refreshThemeChecks();
            Toast.makeText(this, "ظهر الزر العائم",
                    Toast.LENGTH_SHORT).show();
        });
        panelCard.addView(floatShowButton);
        panelCard.addView(buildFloatCustomisation());
        panelCard.addView(separator(16));
        shadeSwitch = iosSwitch();
        shadeSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            onShadeToggled(checked);
        });
        panelCard.addView(switchRow("لوحة تحكم بالثيم",
                "بلاطات النظام فوق، وإشعاراتك تحت بمساحة مريحة.",
                shadeSwitch));
        shadeStatus = text("", 13, SEG_TEXT, false);
        shadeStatus.setPadding(dp(16), 0, dp(16), dp(4));
        panelCard.addView(shadeStatus);
        panelCard.addView(separator(16));
        notifAccessStatus = text("", 13, SEG_TEXT, false);
        notifAccessStatus.setPadding(dp(16), dp(10), dp(16), dp(2));
        panelCard.addView(notifAccessStatus);
        notifAccessButton = capsuleButton("تفعيل وصول الإشعارات",
                BLUE_TINT, BLUE, false);
        notifAccessButton.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46), 6));
        notifAccessButton.setOnClickListener(v -> {
            releaseAllPreviews();
            try {
                startActivity(new Intent(
                        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                Toast.makeText(this,
                        "فعّل «خلفية فيديو حية» من القائمة ثم ارجع",
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "تعذّر فتح إعدادات وصول الإشعارات",
                        Toast.LENGTH_SHORT).show();
            }
        });
        panelCard.addView(notifAccessButton);
        overlayPermButton = capsuleButton(
                "السماح بالرسم فوق التطبيقات", BLUE_TINT, BLUE, false);
        overlayPermButton.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46), 8));
        overlayPermButton.setOnClickListener(v ->
                requestOverlayPermission());
        panelCard.addView(overlayPermButton);
        writePermButton = capsuleButton(
                "السماح بتعديل السطوع والتدوير", BLUE_TINT, BLUE, false);
        writePermButton.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46), 8));
        writePermButton.setOnClickListener(v -> {
            try {
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                Toast.makeText(this,
                        "تعذّر فتح إعدادات تعديل النظام",
                        Toast.LENGTH_SHORT).show();
            }
        });
        panelCard.addView(writePermButton);
        View panelPad = new View(this);
        panelPad.setLayoutParams(new LinearLayout.LayoutParams(1, dp(14)));
        panelCard.addView(panelPad);
        root.addView(panelCard);

        // 2) Theme + glass transparency in one card.
        root.addView(sectionHeader("الثيم"));
        LinearLayout notifCard = card();
        String[] notifNames = {"زجاجي", "داكن", "ملوّن", "ليلي زجاجي"};
        String[] notifDescs = {
                "زجاج أبيض ضبابي",
                "أسود أنيق",
                "تدرّجات ملوّنة",
                "زجاج ليلي بحدود مضيئة"};
        for (int i = 0; i < notifNames.length; i++) {
            if (i > 0) notifCard.addView(separator(16));
            final int theme = i;
            View row = themeOptionRow(notifNames[i], notifDescs[i],
                    notifPreview(theme), notifThemeChecks, null);
            row.setOnClickListener(v -> {
                Prefs.get(this).edit()
                        .putInt(Prefs.KEY_NOTIF_THEME, theme).apply();
                refreshThemeChecks();
                playThemeTone();
                Toast.makeText(this, "ثيم «" + notifNames[theme] + "» ✨",
                        Toast.LENGTH_SHORT).show();
            });
            notifThemeRows.add(row);
            notifCard.addView(row);
        }
        notifCard.addView(separator(16));
        LinearLayout transpBox = new LinearLayout(this);
        transpBox.setOrientation(LinearLayout.VERTICAL);
        transpBox.setPadding(dp(16), dp(12), dp(16), dp(14));
        transpBox.addView(text("شفافية الزجاج", 16, LABEL, false));
        notifTransparencySlider = new AnimatedSlider(this, 0, 100,
                Prefs.getNotifTransparency(this), "%");
        notifTransparencySlider.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 2));
        notifTransparencySlider.setListener((value, fromUser) -> {
            if (!fromUser || updatingUi) return;
            Prefs.get(this).edit()
                    .putInt(Prefs.KEY_NOTIF_TRANSPARENCY, value).apply();
            refreshNotifPreviewBackgrounds();
        });
        transpBox.addView(notifTransparencySlider);
        notifCard.addView(transpBox);
        root.addView(notifCard);

        // 3) Screen extras, grouped in one card.
        root.addView(sectionHeader("إضافات الشاشة"));
        LinearLayout extrasCard = card();
        overlayBarSwitch = iosSwitch();
        overlayBarSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            onOverlayBarToggled(checked);
        });
        extrasCard.addView(switchRow("شريط حالة بالثيم",
                "يغطي شريط النظام؛ سحبه يفتح ستارة النظام الأصلية.",
                overlayBarSwitch));
        overlayBarStatus = text("", 13, SEG_TEXT, false);
        overlayBarStatus.setPadding(dp(16), 0, dp(16), dp(6));
        extrasCard.addView(overlayBarStatus);
        extrasCard.addView(separator(16));
        statusRowSwitch = iosSwitch();
        statusRowSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_STATUS_ROW, checked).apply();
            playThemeTone();
        });
        extrasCard.addView(switchRow("صف حالة فوق الخلفية",
                "وقت وبطارية وشبكة بستايل الثيم، أسفل شريط النظام.",
                statusRowSwitch));
        extrasCard.addView(separator(16));
        lockClockSwitch = iosSwitch();
        lockClockSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_LOCK_CLOCK, checked).apply();
            playThemeTone();
            Toast.makeText(this, checked
                            ? "ساعة الثيم على خلفية القفل"
                            : "أُخفيت ساعة الثيم",
                    Toast.LENGTH_SHORT).show();
        });
        extrasCard.addView(switchRow("ساعة القفل بالثيم",
                "ساعة وتاريخ كبيران على خلفية القفل.", lockClockSwitch));
        root.addView(extrasCard);

        // 4) Sound themes.
        root.addView(sectionHeader("ثيمات الصوت"));
        LinearLayout soundThemeCard = card();
        String[] soundNames = {"ناعم", "واضح", "بدون"};
        String[] soundDescs = {
                "نغمة تأكيد خفيفة",
                "نغمة تأكيد أوضح",
                "لا أصوات تأكيد"};
        for (int i = 0; i < soundNames.length; i++) {
            if (i > 0) soundThemeCard.addView(separator(16));
            final int theme = i;
            View row = themeOptionRow(soundNames[i], soundDescs[i],
                    soundThemePreview(theme), soundThemeChecks, null);
            row.setOnClickListener(v -> {
                Prefs.get(this).edit()
                        .putInt(Prefs.KEY_SOUND_THEME, theme).apply();
                refreshThemeChecks();
                playToneForTheme(theme, true);
            });
            soundThemeRows.add(row);
            soundThemeCard.addView(row);
        }
        root.addView(soundThemeCard);

        // 5) Everything long, folded.
        root.addView(detailsBlock(
                "ثيم الهاتف بالكامل: خلفيتا رئيسية/قفل + زر عائم "
                        + "ولوحة تحكم بالثيم + شريط حالة بالثيم + "
                        + "ساعة قفل بالثيم. أيقونات التطبيقات تحتاج "
                        + "لانشرًا خاصًا (لاحقًا)، وقوائم النظام الداخلية "
                        + "لا يستطيعها أي تطبيق عادي — تحتاج روت أو "
                        + "محرك ثيمات شركة الهاتف. تطبيقات المتجر "
                        + "الشهيرة ترسم واجهتها فوق النظام، وهذا ما "
                        + "نفعله.\n"
                        + "الأذونات: «الرسم فوق التطبيقات» للزر واللوحة "
                        + "والشريط، و«وصول الإشعارات» لعرض إشعاراتك "
                        + "داخل اللوحة (بياناتها في ذاكرة الجهاز فقط، "
                        + "لا تُحفظ ولا تُرسل)، و«تعديل إعدادات النظام» "
                        + "للتدوير والسطوع عند أول استخدام. البلاطات: "
                        + "المصباح والتدوير والسطوع مباشرة، والبيانات "
                        + "والواي فاي والبلوتوث والطيران وعدم الإزعاج "
                        + "تفتح لوحات النظام الرسمية لأن أندرويد يمنع "
                        + "تبديلها مباشرة.\n"
                        + "حدود: الزر والشريط واللوحة قد لا تظهر على "
                        + "شاشة القفل في بعض الهواتف، وقد تغطي أعلى "
                        + "التطبيقات ذات الشاشة الكاملة — أطفئها من "
                        + "مفاتيحها فورًا. تعود بعد إعادة الإقلاع إن "
                        + "تركتها مفعّلة.\n"
                        + "قريبًا: لانشر وأيقونات • أشكال ساعة إضافية • "
                        + "أصوات إشعارات مخصصة."));

        // معلوماتي: developer credits and contact, same order as
        // My Phone, in this app's light iOS-like card style.
        root.addView(sectionHeader("معلوماتي"));
        View devInfo = DevInfo.card(this, -1, -855305, -16777216,
                SECONDARY, 24);
        devInfo.setLayoutParams(lp(-1, -2, 8));
        devInfo.setElevation(dp(1));
        root.addView(devInfo);

        refreshThemeChecks();
        return root;
    }

    /**
     * Floating-button customisation (3.5): its own transparency and
     * size sliders (live), glyph choice, and haptic tick switch.
     * Changes save immediately; the overlay service listens to prefs
     * and restyles/resizes the button in place.
     */
    private View buildFloatCustomisation() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(6));

        box.addView(text("شفافية الزر", 15, LABEL, false));
        floatTransparencySlider = new AnimatedSlider(this, 0, 100,
                Prefs.getFloatTransparency(this), "%");
        floatTransparencySlider.setContentDescription("شفافية الزر العائم");
        floatTransparencySlider.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0));
        floatTransparencySlider.setListener((value, fromUser) -> {
            if (!fromUser || updatingUi) return;
            Prefs.get(this).edit()
                    .putInt(Prefs.KEY_FLOAT_TRANSPARENCY, value).apply();
        });
        box.addView(floatTransparencySlider);

        box.addView(text("حجم الزر", 15, LABEL, false));
        floatSizeSlider = new AnimatedSlider(this, 44, 72,
                Prefs.getFloatSizeDp(this), "");
        floatSizeSlider.setContentDescription("حجم الزر العائم");
        floatSizeSlider.setLayoutParams(lp(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0));
        floatSizeSlider.setListener((value, fromUser) -> {
            if (!fromUser || updatingUi) return;
            Prefs.get(this).edit()
                    .putInt(Prefs.KEY_FLOAT_SIZE, value).apply();
        });
        box.addView(floatSizeSlider);

        floatIconSeg = new Segmented(
                new String[]{"منزلقات", "شبكة", "نجمة", "نقطة"}, 38,
                chosen -> {
                    if (updatingUi) return;
                    Prefs.get(this).edit()
                            .putInt(Prefs.KEY_FLOAT_ICON, chosen).apply();
                    playThemeTone();
                });
        box.addView(settingRow("أيقونة الزر", floatIconSeg));

        floatVibrateSwitch = iosSwitch();
        floatVibrateSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_FLOAT_VIBRATE, checked).apply();
        });
        box.addView(switchRow("اهتزاز خفيف",
                "نبضة قصيرة عند فتح اللوحة وإغلاقها.",
                floatVibrateSwitch));
        return box;
    }

    private View themeOptionRow(String string, String string2, View view, List<View> list, View view2) {
        LinearLayout.LayoutParams layoutParams;
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(this.dp(16), this.dp(14), this.dp(16), this.dp(14));
        linearLayout.addView(view);
        LinearLayout linearLayout2 = new LinearLayout((Context)this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 10));
        LinearLayout linearLayout3 = new LinearLayout((Context)this);
        linearLayout3.setOrientation(1);
        linearLayout3.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout3.addView((View)this.text(string, 16.0f, -16777216, true));
        linearLayout3.addView((View)this.text(string2, 12.5f, -7434605, false));
        linearLayout2.addView((View)linearLayout3);
        if (view2 != null) {
            layoutParams = (LinearLayout.LayoutParams)view2.getLayoutParams();
            layoutParams.setMarginEnd(this.dp(10));
            linearLayout2.addView(view2);
        }
        FrameLayout checkBox = new FrameLayout((Context)this);
        checkBox.setBackground((Drawable)this.rounded(-1379329, 12));
        checkBox.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(30), this.dp(30)));
        Icons.IconView checkIcon = new Icons.IconView((Context)this,
                Icons.CHECK, -16745729);
        FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(
                this.dp(18), this.dp(18));
        checkLp.gravity = 17;
        checkBox.addView((View)checkIcon, checkLp);
        list.add(checkBox);
        linearLayout2.addView((View)checkBox);
        linearLayout.addView((View)linearLayout2);
        return linearLayout;
    }

    private View notifPreview(int n) {
        int[] nArray;
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(this.dp(12), this.dp(12), this.dp(12), this.dp(12));
        if (n == 3) {
            int[] nArray2 = new int[3];
            nArray2[0] = -15003595;
            nArray2[1] = -13821106;
            nArray = nArray2;
            nArray2[2] = -15785945;
        } else {
            int[] nArray3 = new int[2];
            nArray3[0] = -7420420;
            nArray = nArray3;
            nArray3[1] = -2046980;
        }
        GradientDrawable gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, nArray);
        gradientDrawable.setCornerRadius((float)this.dp(18));
        linearLayout.setBackground((Drawable)gradientDrawable);
        linearLayout.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 0));
        linearLayout.addView(this.notifCard(n, Icons.MESSAGE, "الرسائل", "وصلت الرسالة الجديدة، افتحها الآن", "الآن"));
        View view = new View((Context)this);
        view.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(1), this.dp(8)));
        linearLayout.addView(view);
        linearLayout.addView(this.notifCard(n, Icons.CAMERA, "الكاميرا", "تم حفظ الصورة في الألبوم", "قبل دقيقتين"));
        return linearLayout;
    }

    private View notifCard(int n, int icon, String string2, String string3, String string4) {
        int n2;
        int n3;
        int n4;
        GradientDrawable gradientDrawable;
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(this.dp(12), this.dp(10), this.dp(12), this.dp(10));
        switch (n) {
            case 1: {
                gradientDrawable = this.rounded(OverlayDrawer.glassAlpha(-434365410, Prefs.getNotifTransparency((Context)this)), 18);
                n4 = -1;
                n3 = -3026474;
                n2 = -7434605;
                break;
            }
            case 2: {
                gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{OverlayDrawer.glassAlpha(-231422119, Prefs.getNotifTransparency((Context)this)), OverlayDrawer.glassAlpha(-234191617, Prefs.getNotifTransparency((Context)this))});
                gradientDrawable.setCornerRadius((float)this.dp(18));
                n4 = -1;
                n3 = -218103809;
                n2 = -637534209;
                break;
            }
            case 3: {
                gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{OverlayDrawer.glassAlpha(-869655731, Prefs.getNotifTransparency((Context)this)), OverlayDrawer.glassAlpha(-871099352, Prefs.getNotifTransparency((Context)this))});
                gradientDrawable.setCornerRadius((float)this.dp(18));
                gradientDrawable.setStroke(Math.max(1, this.dp(1)), -8561409);
                n4 = -659201;
                n3 = -3160843;
                n2 = -6451232;
                break;
            }
            default: {
                gradientDrawable = this.rounded(OverlayDrawer.glassAlpha(-419430401, Prefs.getNotifTransparency((Context)this)), 18);
                n4 = -16777216;
                n3 = -12829629;
                n2 = -7434605;
            }
        }
        linearLayout.setBackground((Drawable)gradientDrawable);
        if (n == 3) {
            linearLayout.setElevation((float)this.dp(3));
        }
        this.notifPreviewCards.add((View)linearLayout);
        this.notifPreviewCardThemes.add(n);
        FrameLayout iconBox = new FrameLayout((Context)this);
        iconBox.setBackground((Drawable)this.rounded(n == 3 ? -12768658 : -855305, 11));
        iconBox.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(38), this.dp(38)));
        Icons.IconView iconView = new Icons.IconView((Context)this, icon,
                n == 3 ? -1 : -16745729);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                this.dp(22), this.dp(22));
        iconLp.gravity = 17;
        iconBox.addView((View)iconView, iconLp);
        linearLayout.addView((View)iconBox);
        LinearLayout linearLayout2 = new LinearLayout((Context)this);
        linearLayout2.setOrientation(1);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams.setMarginStart(this.dp(10));
        linearLayout2.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
        LinearLayout linearLayout3 = new LinearLayout((Context)this);
        linearLayout3.setOrientation(0);
        TextView textView2 = this.text(string2, 13.5f, n4, true);
        textView2.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout3.addView((View)textView2);
        linearLayout3.addView((View)this.text(string4, 11.0f, n2, false));
        linearLayout2.addView((View)linearLayout3);
        linearLayout2.addView((View)this.text(string3, 12.5f, n3, false));
        linearLayout.addView((View)linearLayout2);
        return linearLayout;
    }

    private View soundThemePreview(int n) {
        FrameLayout box = new FrameLayout((Context)this);
        box.setBackground((Drawable)this.rounded(-1379329, 14));
        box.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(this.dp(52), this.dp(42)));
        Icons.IconView icon = new Icons.IconView((Context)this,
                n == 2 ? Icons.VOLUME_OFF : Icons.VOLUME, -16745729);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                this.dp(24), this.dp(24));
        iconLp.gravity = 17;
        box.addView((View)icon, iconLp);
        return box;
    }

    private void refreshNotifPreviewBackgrounds() {
        int n = Prefs.getNotifTransparency((Context)this);
        for (int i = 0; i < this.notifPreviewCards.size(); ++i) {
            GradientDrawable gradientDrawable;
            int n2 = this.notifPreviewCardThemes.get(i);
            switch (n2) {
                case 1: {
                    gradientDrawable = this.rounded(OverlayDrawer.glassAlpha(-434365410, n), 18);
                    break;
                }
                case 2: {
                    gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{OverlayDrawer.glassAlpha(-231422119, n), OverlayDrawer.glassAlpha(-234191617, n)});
                    gradientDrawable.setCornerRadius((float)this.dp(18));
                    break;
                }
                case 3: {
                    gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{OverlayDrawer.glassAlpha(-869655731, n), OverlayDrawer.glassAlpha(-871099352, n)});
                    gradientDrawable.setCornerRadius((float)this.dp(18));
                    gradientDrawable.setStroke(Math.max(1, this.dp(1)), -8561409);
                    break;
                }
                default: {
                    gradientDrawable = this.rounded(OverlayDrawer.glassAlpha(-419430401, n), 18);
                }
            }
            this.notifPreviewCards.get(i).setBackground((Drawable)gradientDrawable);
        }
    }

    private void refreshThemeChecks() {
        if (notifAccessStatus != null) {
            boolean enabled = ThemeNotificationListener.isEnabled(this);
            int count = NotificationStore.size();
            notifAccessStatus.setText(enabled
                    ? "وصول الإشعارات: مفعّل (" + count + " حاليًا)"
                    : "وصول الإشعارات: غير مفعّل — اللوحة بلا "
                            + "إشعارات حقيقية بدونه.");
            // Granted permissions lose their request button entirely.
            notifAccessButton.setVisibility(enabled
                    ? View.GONE : View.VISIBLE);
        }
        updatingUi = true;
        if (floatSwitch != null) {
            floatSwitch.setChecked(Prefs.isFloatButtonOn(this));
        }
        if (shadeSwitch != null) {
            shadeSwitch.setChecked(Prefs.isShadeOn(this));
        }
        if (overlayBarSwitch != null) {
            overlayBarSwitch.setChecked(Prefs.isStatusBarOverlayOn(this));
        }
        if (statusRowSwitch != null) {
            statusRowSwitch.setChecked(Prefs.isStatusRowOn(this));
        }
        if (lockClockSwitch != null) {
            lockClockSwitch.setChecked(Prefs.isLockClockOn(this));
        }
        updatingUi = false;
        boolean canDraw = StatusBarOverlayService.canDraw(this);
        if (floatStatus != null) {
            boolean on = Prefs.isFloatButtonOn(this);
            boolean hidden = Prefs.isFloatButtonHidden(this);
            floatStatus.setText(!on
                    ? "الحالة: مطفأ."
                    : !canDraw
                    ? "الحالة: يحتاج إذن «الرسم فوق التطبيقات»."
                    : hidden
                    ? "الحالة: مخفي مؤقتًا — أظهره بالزر أسفل."
                    : "الحالة: يعمل — انقره لفتح اللوحة.");
            if (floatShowButton != null) {
                floatShowButton.setVisibility(on && hidden
                        ? View.VISIBLE : View.GONE);
            }
        }
        if (shadeStatus != null) {
            boolean on = Prefs.isShadeOn(this);
            shadeStatus.setText(!on
                    ? "الحالة: مطفأة."
                    : !canDraw
                    ? "الحالة: تحتاج إذن «الرسم فوق التطبيقات»."
                    : "الحالة: تعمل — افتحها من الزر العائم.");
        }
        if (overlayBarStatus != null) {
            boolean on = Prefs.isStatusBarOverlayOn(this);
            overlayBarStatus.setText(!on
                    ? "الحالة: مطفأ."
                    : canDraw
                    ? "الحالة: يعمل فوق شريط النظام."
                    : "الحالة: يحتاج إذن «الرسم فوق التطبيقات».");
        }
        if (notifTransparencySlider != null) {
            notifTransparencySlider.setValueSilently(
                    Prefs.getNotifTransparency(this));
        }
        if (overlayPermButton != null) {
            boolean needsOverlay = Prefs.isFloatButtonOn(this)
                    || Prefs.isShadeOn(this)
                    || Prefs.isStatusBarOverlayOn(this);
            overlayPermButton.setVisibility(
                    needsOverlay && !canDraw ? View.VISIBLE : View.GONE);
        }
        if (writePermButton != null) {
            writePermButton.setVisibility(
                    Settings.System.canWrite(this)
                            ? View.GONE : View.VISIBLE);
        }
        if (floatTransparencySlider != null) {
            floatTransparencySlider.setValueSilently(
                    Prefs.getFloatTransparency(this));
        }
        if (floatSizeSlider != null) {
            floatSizeSlider.setValueSilently(Prefs.getFloatSizeDp(this));
        }
        if (floatIconSeg != null) {
            floatIconSeg.setSelected(Prefs.getFloatIcon(this));
        }
        if (floatVibrateSwitch != null) {
            updatingUi = true;
            floatVibrateSwitch.setChecked(Prefs.isFloatVibrateOn(this));
            updatingUi = false;
        }
        refreshNotifPreviewBackgrounds();
        int notif = Prefs.getNotifTheme(this);
        for (int i = 0; i < notifThemeChecks.size(); i++) {
            notifThemeChecks.get(i).setVisibility(
                    i == notif ? View.VISIBLE : View.INVISIBLE);
        }
        int sound = Prefs.getSoundTheme(this);
        for (int i = 0; i < soundThemeChecks.size(); i++) {
            soundThemeChecks.get(i).setVisibility(
                    i == sound ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void requestOverlayPermission() {
        Toast.makeText(this,
                "اسمح لـ«خلفية فيديو حية» بالرسم فوق التطبيقات ثم ارجع",
                Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ignored) {
                Toast.makeText(this,
                        "تعذّر فتح إعدادات الرسم فوق التطبيقات",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** Floating button switch: permission flow + start/stop. */
    private void onFloatToggled(boolean checked) {
        Prefs.get(this).edit()
                .putBoolean(Prefs.KEY_FLOAT_BUTTON, checked)
                .putBoolean(Prefs.KEY_FLOAT_HIDDEN, false)
                .apply();
        if (!checked) {
            if (!Prefs.isShadeOn(this)
                    && !Prefs.isStatusBarOverlayOn(this)) {
                StatusBarOverlayService.stop(this);
            } else {
                StatusBarOverlayService.startIfEnabled(this);
            }
            Toast.makeText(this, "أُخفي الزر العائم",
                    Toast.LENGTH_SHORT).show();
        } else if (StatusBarOverlayService.canDraw(this)) {
            // The panel opens from the button: enable it too.
            if (!Prefs.isShadeOn(this)) {
                Prefs.get(this).edit()
                        .putBoolean(Prefs.KEY_SHADE, true).apply();
            }
            StatusBarOverlayService.startIfEnabled(this);
            Toast.makeText(this,
                    "الزر العائم يعمل — انقره لفتح اللوحة، "
                            + "واسحبه لأي مكان",
                    Toast.LENGTH_LONG).show();
        } else {
            if (!Prefs.isShadeOn(this)) {
                Prefs.get(this).edit()
                        .putBoolean(Prefs.KEY_SHADE, true).apply();
            }
            requestOverlayPermission();
        }
        playThemeTone();
        refreshThemeChecks();
    }

    /** Floating status bar switch: permission flow + start/stop. */
    private void onOverlayBarToggled(boolean checked) {
        Prefs.get(this).edit()
                .putBoolean(Prefs.KEY_STATUS_BAR_OVERLAY, checked).apply();
        if (!checked) {
            if (!Prefs.isShadeOn(this) && !Prefs.isFloatButtonOn(this)) {
                StatusBarOverlayService.stop(this);
            } else {
                StatusBarOverlayService.startIfEnabled(this);
            }
            Toast.makeText(this, "أُزيل شريط حالة الثيم",
                    Toast.LENGTH_SHORT).show();
            refreshThemeChecks();
            return;
        }
        // The floating bar covers the system bar, so the decorative
        // row on the wallpaper would duplicate it: turn that off.
        if (Prefs.isStatusRowOn(this)) {
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_STATUS_ROW, false).apply();
        }
        if (StatusBarOverlayService.canDraw(this)) {
            StatusBarOverlayService.startIfEnabled(this);
            Toast.makeText(this, "شريط حالة الثيم يعمل",
                    Toast.LENGTH_SHORT).show();
        } else {
            requestOverlayPermission();
        }
        playThemeTone();
        refreshThemeChecks();
    }

    /** Control panel switch: opens from the floating button (3.4). */
    private void onShadeToggled(boolean checked) {
        Prefs.get(this).edit()
                .putBoolean(Prefs.KEY_SHADE, checked).apply();
        if (!checked) {
            if (!Prefs.isStatusBarOverlayOn(this)
                    && !Prefs.isFloatButtonOn(this)) {
                StatusBarOverlayService.stop(this);
            } else {
                StatusBarOverlayService.startIfEnabled(this);
            }
            Toast.makeText(this, "أُطفئت لوحة التحكم بالثيم",
                    Toast.LENGTH_SHORT).show();
            refreshThemeChecks();
            return;
        }
        // The panel opens from the floating button: enable it too.
        if (!Prefs.isFloatButtonOn(this)) {
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_FLOAT_BUTTON, true)
                    .putBoolean(Prefs.KEY_FLOAT_HIDDEN, false)
                    .apply();
        }
        if (StatusBarOverlayService.canDraw(this)) {
            StatusBarOverlayService.startIfEnabled(this);
            Toast.makeText(this,
                    "لوحة التحكم تعمل — افتحها من الزر العائم",
                    Toast.LENGTH_LONG).show();
        } else {
            requestOverlayPermission();
        }
        playThemeTone();
        refreshThemeChecks();
    }

    private void playThemeTone() {
        this.playToneForTheme(Prefs.getSoundTheme((Context)this), false);
    }

    private void playToneForTheme(int n, boolean bl) {
        boolean bl2;
        if (!this.foreground) {
            return;
        }
        if (n == 2) {
            if (bl) {
                Toast.makeText((Context)this, (CharSequence)"ثيم «بدون» صامت — لا نغمة", (int)0).show();
            }
            return;
        }
        SlotPage slotPage = this.currentSlotPage();
        boolean bl3 = bl2 = slotPage != null && Prefs.isTestSoundOn((Context)this, slotPage.slot) && Prefs.getSound((Context)this, slotPage.slot);
        if (bl2) {
            return;
        }
        new Thread(() -> {
            ToneGenerator toneGenerator = null;
            try {
                toneGenerator = new ToneGenerator(3, n == 1 ? 85 : 40);
                toneGenerator.startTone(n == 1 ? 24 : 25, n == 1 ? 140 : 90);
                Thread.sleep(n == 1 ? 220L : 170L);
            }
            catch (Exception exception) {
            }
            finally {
                if (toneGenerator != null) {
                    try {
                        toneGenerator.release();
                    }
                    catch (Exception exception) {}
                }
            }
        }).start();
    }

    private void refreshSlotPage(SlotPage slotPage) {
        int n;
        int n2;
        String string = slotPage.slot;
        boolean bl = "lock".equals(string);
        boolean bl2 = Prefs.isPaused((Context)this, string);
        if (bl2) {
            slotPage.pausedBadge.setText((CharSequence)("الخلفية موقوفة — ضغطة مطوّلة لاستئنافها."));
            slotPage.pausedBadge.setVisibility(0);
        } else {
            slotPage.pausedBadge.setVisibility(8);
        }
        List<File> list = Prefs.playlistFiles((Context)this, string);
        List<String> list2 = Prefs.playlistNames((Context)this, string);
        if (list.isEmpty()) {
            slotPage.playlistInfo.setText((CharSequence)("لا وسائط بعد — تظهر خلفية ملوّنة افتراضيًا."));
        } else {
            StringBuilder stringBuilder = new StringBuilder();
            stringBuilder.append("وسائط ").append(MainActivity.slotName(string)).append(": ").append(list.size()).append(" (خاصة بهذه الشاشة فقط)");
            n2 = Prefs.getIndex((Context)this, string);
            for (n = 0; n < list2.size() && n < 6; ++n) {
                stringBuilder.append("\n").append(n == n2 ? "▶ " : "• ");
                if (n < list.size()) {
                    stringBuilder.append(Prefs.isImageFile(list.get(n)) ? "[صورة] " : "[فيديو] ");
                }
                stringBuilder.append(list2.get(n));
            }
            if (list2.size() > 6) {
                stringBuilder.append("\n• …");
            }
            slotPage.playlistInfo.setText((CharSequence)stringBuilder.toString());
        }
        slotPage.nextButton.setEnabled(list.size() >= 2);
        slotPage.nextButton.setAlpha(list.size() >= 2 ? 1.0f : 0.45f);
        slotPage.statusInfo.setText((CharSequence)this.wallpaperStatusText());
        this.updatingUi = true;
        slotPage.testSoundSwitch.setChecked(Prefs.isTestSoundOn((Context)this, string));
        slotPage.soundSwitch.setChecked(Prefs.getSound((Context)this, string));
        slotPage.scaleSeg.setSelected(Prefs.getScale((Context)this, string));
        float f = Prefs.getSpeed((Context)this, string);
        n2 = 1;
        for (n = 0; n < this.speeds.length; ++n) {
            if (!(Math.abs(this.speeds[n] - f) < 0.01f)) continue;
            n2 = n;
        }
        slotPage.speedSeg.setSelected(n2);
        n = Prefs.getAutoMin((Context)this, string);
        int n3 = 0;
        for (int i = 0; i < this.autoOptions.length; ++i) {
            if (this.autoOptions[i] != n) continue;
            n3 = i;
        }
        slotPage.autoSeg.setSelected(n3);
        this.updatingUi = false;
        if (bl) {
            slotPage.soundSubtitle.setText((CharSequence)"يُسمَع والهاتف مقفل ما دامت الشاشة مضيئة.");
        } else {
            slotPage.soundSubtitle.setText((CharSequence)"يتبع صوت الوسائط، وينقطع عند القفل أو فتح تطبيق.");
        }
        this.updateScaleNote(slotPage);
        this.updateTestSoundUi(slotPage);
        this.refreshEffectsUi(slotPage);
        this.refreshPreview(slotPage);
    }

    private WallpaperActiveState wallpaperActiveState() {
        try {
            WallpaperManager wallpaperManager = WallpaperManager.getInstance((Context)this);
            WallpaperActiveState wallpaperActiveState = new WallpaperActiveState();
            wallpaperActiveState.supported = wallpaperManager.isWallpaperSupported();
            if (!wallpaperActiveState.supported) {
                return wallpaperActiveState;
            }
            WallpaperInfo wallpaperInfo = wallpaperManager.getWallpaperInfo();
            boolean bl = wallpaperActiveState.homeActive = wallpaperInfo != null && this.getPackageName().equals(wallpaperInfo.getPackageName());
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    Method method = WallpaperManager.class.getMethod("getWallpaperInfo", Integer.TYPE);
                    WallpaperInfo wallpaperInfo2 = (WallpaperInfo)method.invoke(wallpaperManager, 2);
                    wallpaperActiveState.lockActive = wallpaperInfo2 != null && this.getPackageName().equals(wallpaperInfo2.getPackageName());
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
            return wallpaperActiveState;
        }
        catch (Exception exception) {
            return null;
        }
    }

    private String wallpaperStatusText() {
        WallpaperActiveState state = wallpaperActiveState();
        if (state == null) return "الحالة: تعذّر التحقق على هذا الجهاز.";
        if (!state.supported) return "الحالة: الجهاز لا يدعم الخلفيات الحية.";
        if (state.homeActive && Boolean.TRUE.equals(state.lockActive)) {
            return "الحالة: نشطة على الشاشتين — التغييرات تنطبق تلقائيًا.";
        }
        if (state.homeActive && Boolean.FALSE.equals(state.lockActive)) {
            return "الحالة: نشطة على الرئيسية فقط — أعد التعيين "
                    + "واختر «الشاشتان معًا».";
        }
        if (!state.homeActive && Boolean.TRUE.equals(state.lockActive)) {
            return "الحالة: نشطة على القفل فقط — أعد التعيين "
                    + "واختر «الشاشتان معًا».";
        }
        if (state.homeActive) {
            return "الحالة: نشطة — التغييرات تنطبق تلقائيًا.";
        }
        return "الحالة: غير نشطة — اضغط زر التعيين واختر «الشاشتان معًا».";
    }

    private void applyPreviewLayout(SlotPage slotPage) {
        int n = Prefs.getScale((Context)this, slotPage.slot);
        boolean bl = n == 3 || n == 1;
        slotPage.blurImage.setVisibility(bl && slotPage.blurImage.getDrawable() != null ? 0 : 8);
        slotPage.blurDim.setVisibility(slotPage.blurImage.getVisibility());
        int n2 = this.getResources().getDisplayMetrics().widthPixels - this.dp(32);
        int n3 = this.dp(330);
        int n4 = n2;
        int n5 = n3;
        if (bl && slotPage.mediaW > 0 && slotPage.mediaH > 0) {
            float f;
            float f2;
            float f3;
            float f4 = this.getResources().getDisplayMetrics().widthPixels;
            float f5 = this.getResources().getDisplayMetrics().heightPixels;
            if (n == 3) {
                f3 = (float)(slotPage.mediaW * n2) / Math.max(1.0f, f4);
                f = Math.min((float)n2 / f3, (float)n3 / (f2 = (float)(slotPage.mediaH * n3) / Math.max(1.0f, f5)));
                if (f < 1.0f) {
                    f3 *= f;
                    f2 *= f;
                }
            } else {
                f = Math.min((float)n2 / (float)slotPage.mediaW, (float)n3 / (float)slotPage.mediaH);
                f3 = (float)slotPage.mediaW * f;
                f2 = (float)slotPage.mediaH * f;
            }
            n4 = Math.max(this.dp(28), Math.round(f3));
            n5 = Math.max(this.dp(28), Math.round(f2));
        }
        for (View view : new View[]{slotPage.video, slotPage.image}) {
            FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(n4, n5);
            layoutParams.gravity = 17;
            view.setLayoutParams((ViewGroup.LayoutParams)layoutParams);
        }
        slotPage.image.setScaleType(n == 0 ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_XY);
    }

    private Bitmap blurredCopy(Bitmap bitmap) {
        try {
            int n = 24;
            int n2 = Math.max(1, (int)(24.0f * (float)bitmap.getHeight() / (float)Math.max(1, bitmap.getWidth())));
            return Bitmap.createScaledBitmap((Bitmap)bitmap, (int)n, (int)n2, (boolean)true);
        }
        catch (Exception exception) {
            return null;
        }
    }

    private void loadBlurFrameAsync(SlotPage slotPage, File file) {
        String string = file.getAbsolutePath();
        if (string.equals(slotPage.blurImage.getTag())) {
            return;
        }
        slotPage.blurImage.setTag((Object)string);
        new Thread(() -> {
            Bitmap bitmap = null;
            MediaMetadataRetriever mediaMetadataRetriever = null;
            try {
                mediaMetadataRetriever = new MediaMetadataRetriever();
                mediaMetadataRetriever.setDataSource(string);
                bitmap = mediaMetadataRetriever.getScaledFrameAtTime(0L, 2, 72, 128);
                if (bitmap == null) {
                    bitmap = mediaMetadataRetriever.getFrameAtTime(0L, 2);
                }
            }
            catch (Exception exception) {
            }
            finally {
                if (mediaMetadataRetriever != null) {
                    try {
                        mediaMetadataRetriever.release();
                    }
                    catch (Exception exception) {}
                }
            }
            Bitmap bitmap2 = bitmap == null ? null : this.blurredCopy(bitmap);
            this.runOnUiThread(() -> {
                if (!string.equals(slotPage.blurImage.getTag())) {
                    return;
                }
                if (bitmap2 != null) {
                    slotPage.blurImage.setImageBitmap(bitmap2);
                }
                this.applyPreviewEffects(slotPage);
                this.applyPreviewLayout(slotPage);
            });
        }).start();
    }

    private void refreshPreview(SlotPage slotPage) {
        if (this.currentSlotPage() != slotPage || !this.foreground) {
            this.releasePreview(slotPage);
            return;
        }
        File file = Prefs.currentFile((Context)this, slotPage.slot);
        if (file == null) {
            this.releasePreview(slotPage);
            slotPage.placeholder.setVisibility(0);
            return;
        }
        slotPage.placeholder.setVisibility(8);
        if (Prefs.isImageFile(file)) {
            this.stopPreviewVideo(slotPage);
            slotPage.thumb.setVisibility(8);
            slotPage.image.setVisibility(0);
            String string = file.getAbsolutePath();
            if (!string.equals(slotPage.image.getTag())) {
                slotPage.image.setTag((Object)string);
                Bitmap bitmap = this.loadPreviewBitmap(file);
                if (bitmap != null) {
                    slotPage.image.setImageBitmap(bitmap);
                    int[] nArray = this.naturalImageSize(file, bitmap);
                    slotPage.mediaW = nArray[0];
                    slotPage.mediaH = nArray[1];
                    Bitmap bitmap2 = this.blurredCopy(bitmap);
                    slotPage.blurImage.setTag((Object)string);
                    if (bitmap2 != null) {
                        slotPage.blurImage.setImageBitmap(bitmap2);
                    }
                }
            }
            this.applyPreviewEffects(slotPage);
            this.applyPreviewLayout(slotPage);
            return;
        }
        slotPage.image.setVisibility(8);
        this.loadBlurFrameAsync(slotPage, file);
        String string = file.getAbsolutePath();
        Object object = slotPage.video.getTag();
        if (object == null || !string.equals(object)) {
            this.stopPreviewVideo(slotPage);
            slotPage.loadingPath = string;
            slotPage.video.setTag((Object)string);
            slotPage.video.setVisibility(4);
            this.loadThumbAsync(slotPage, file);
            slotPage.video.setVideoPath(string);
        } else if (!slotPage.video.isPlaying() && slotPage.player != null) {
            slotPage.video.setVisibility(0);
            slotPage.thumb.setVisibility(8);
            try {
                slotPage.video.start();
            }
            catch (Exception exception) {
                // empty catch block
            }
            this.applyPreviewAudio(slotPage);
        }
        this.applyPreviewEffects(slotPage);
        this.applyPreviewLayout(slotPage);
    }

    private void loadThumbAsync(SlotPage slotPage, File file) {
        String string = file.getAbsolutePath();
        int n = slotPage.previewGeneration;
        slotPage.thumb.setImageBitmap(null);
        slotPage.thumb.setVisibility(0);
        new Thread(() -> {
            Bitmap bitmap = null;
            MediaMetadataRetriever mediaMetadataRetriever = null;
            try {
                mediaMetadataRetriever = new MediaMetadataRetriever();
                mediaMetadataRetriever.setDataSource(string);
                bitmap = mediaMetadataRetriever.getScaledFrameAtTime(0L, 2, 360, 640);
                if (bitmap == null) {
                    bitmap = mediaMetadataRetriever.getFrameAtTime(0L, 2);
                }
            }
            catch (Exception exception) {
            }
            finally {
                if (mediaMetadataRetriever != null) {
                    try {
                        mediaMetadataRetriever.release();
                    }
                    catch (Exception exception) {}
                }
            }
            Bitmap bitmap2 = bitmap;
            this.runOnUiThread(() -> {
                if (bitmap2 == null) {
                    return;
                }
                if (slotPage.previewGeneration != n || this.currentSlotPage() != slotPage || !string.equals(slotPage.loadingPath) || slotPage.player != null) {
                    return;
                }
                slotPage.thumb.setImageBitmap(bitmap2);
                slotPage.thumb.setVisibility(0);
                this.applyPreviewEffects(slotPage);
            });
        }).start();
    }

    private int[] naturalImageSize(File file, Bitmap bitmap) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile((String)file.getAbsolutePath(), (BitmapFactory.Options)options);
            int n = options.outWidth;
            int n2 = options.outHeight;
            if (n <= 0 || n2 <= 0) {
                return new int[]{bitmap.getWidth(), bitmap.getHeight()};
            }
            try {
                ExifInterface exifInterface = new ExifInterface(file.getAbsolutePath());
                int n3 = exifInterface.getAttributeInt("Orientation", 1);
                if (n3 == 6 || n3 == 8 || n3 == 5 || n3 == 7) {
                    return new int[]{n2, n};
                }
            }
            catch (Exception exception) {
                // empty catch block
            }
            return new int[]{n, n2};
        }
        catch (Exception exception) {
            return new int[]{bitmap.getWidth(), bitmap.getHeight()};
        }
    }

    private void stopPreviewVideo(SlotPage slotPage) {
        ++slotPage.previewGeneration;
        slotPage.loadingPath = null;
        this.mutePreview(slotPage);
        try {
            slotPage.video.stopPlayback();
        }
        catch (Exception exception) {
            // empty catch block
        }
        slotPage.video.setTag(null);
        slotPage.player = null;
        slotPage.video.setVisibility(4);
    }

    private void releasePreview(SlotPage slotPage) {
        if (slotPage == null) {
            return;
        }
        this.stopPreviewVideo(slotPage);
        slotPage.thumb.setImageBitmap(null);
        slotPage.thumb.setVisibility(8);
        slotPage.image.setImageBitmap(null);
        slotPage.image.setTag(null);
        slotPage.image.setVisibility(8);
        slotPage.blurImage.setImageBitmap(null);
        slotPage.blurImage.setTag(null);
        slotPage.blurImage.setVisibility(8);
        slotPage.blurDim.setVisibility(8);
        slotPage.dimOverlay.setVisibility(8);
    }

    private void mutePreview(SlotPage slotPage) {
        if (slotPage != null && slotPage.player != null) {
            try {
                slotPage.player.setVolume(0.0f, 0.0f);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
    }

    private void releaseAllPreviews() {
        this.releasePreview(this.homePage);
        this.releasePreview(this.lockPage);
        this.abandonPreviewFocus();
    }

    private void applyPreviewAudio(SlotPage slotPage) {
        boolean bl;
        if (slotPage == null || slotPage.player == null) {
            return;
        }
        boolean bl2 = bl = this.foreground && this.currentSlotPage() == slotPage && Prefs.isTestSoundOn((Context)this, slotPage.slot) && Prefs.getSound((Context)this, slotPage.slot);
        if (bl) {
            this.requestPreviewFocus();
            float f = this.focusLost ? 0.0f : 1.0f;
            try {
                slotPage.player.setVolume(f, f);
            }
            catch (Exception exception) {}
        } else {
            this.mutePreview(slotPage);
            if (this.currentSlotPage() == slotPage) {
                this.abandonPreviewFocus();
            }
        }
        try {
            int n = Prefs.getScale((Context)this, slotPage.slot);
            slotPage.player.setVideoScalingMode(n == 0 ? 2 : 1);
        }
        catch (Exception exception) {
            // empty catch block
        }
        try {
            if (slotPage.video.isPlaying()) {
                slotPage.player.setPlaybackParams(new PlaybackParams().setSpeed(Prefs.getSpeed((Context)this, slotPage.slot)));
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void requestPreviewFocus() {
        if (this.audioManager == null || this.focusHeld) {
            return;
        }
        try {
            int n;
            if (this.focusRequest == null) {
                this.focusRequest = new AudioFocusRequest.Builder(2).setAudioAttributes(new AudioAttributes.Builder().setUsage(1).setContentType(3).build()).setOnAudioFocusChangeListener(this.focusListener).setWillPauseWhenDucked(true).build();
            }
            this.focusHeld = (n = this.audioManager.requestAudioFocus(this.focusRequest)) == 1;
            this.focusLost = !this.focusHeld;
        }
        catch (Exception exception) {
            this.focusLost = true;
        }
    }

    private void abandonPreviewFocus() {
        if (this.audioManager != null && this.focusRequest != null && this.focusHeld) {
            try {
                this.audioManager.abandonAudioFocusRequest(this.focusRequest);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        this.focusHeld = false;
        this.focusLost = false;
    }

    private Bitmap loadPreviewBitmap(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile((String)file.getAbsolutePath(), (BitmapFactory.Options)options);
        if (options.outWidth <= 0) {
            return null;
        }
        int n = 1;
        while (options.outWidth / (n * 2) >= 600 && options.outHeight / (n * 2) >= 900) {
            n *= 2;
        }
        BitmapFactory.Options options2 = new BitmapFactory.Options();
        options2.inSampleSize = n;
        Bitmap bitmap = BitmapFactory.decodeFile((String)file.getAbsolutePath(), (BitmapFactory.Options)options2);
        if (bitmap == null) {
            return null;
        }
        try {
            ExifInterface exifInterface = new ExifInterface(file.getAbsolutePath());
            int n2 = exifInterface.getAttributeInt("Orientation", 1);
            Matrix matrix = new Matrix();
            switch (n2) {
                case 6: {
                    matrix.postRotate(90.0f);
                    break;
                }
                case 3: {
                    matrix.postRotate(180.0f);
                    break;
                }
                case 8: {
                    matrix.postRotate(270.0f);
                    break;
                }
                case 2: {
                    matrix.postScale(-1.0f, 1.0f);
                    break;
                }
                case 4: {
                    matrix.postScale(1.0f, -1.0f);
                    break;
                }
                default: {
                    return bitmap;
                }
            }
            Bitmap bitmap2 = Bitmap.createBitmap((Bitmap)bitmap, (int)0, (int)0, (int)bitmap.getWidth(), (int)bitmap.getHeight(), (Matrix)matrix, (boolean)true);
            if (bitmap2 != bitmap) {
                bitmap.recycle();
            }
            return bitmap2;
        }
        catch (Exception exception) {
            try {
                return bitmap;
            }
            catch (Exception | OutOfMemoryError throwable) {
                return null;
            }
        }
    }

    private void pickMedia(SlotPage slotPage) {
        this.pickingSlot = slotPage.slot;
        this.releaseAllPreviews();
        Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
        intent.addCategory("android.intent.category.OPENABLE");
        intent.setType("*/*");
        intent.putExtra("android.intent.extra.MIME_TYPES", new String[]{"video/*", "image/*"});
        intent.putExtra("android.intent.extra.ALLOW_MULTIPLE", true);
        try {
            this.startActivityForResult(intent, 42);
        }
        catch (Exception exception) {
            Toast.makeText((Context)this, (CharSequence)"لا يوجد تطبيق لاختيار الملفات على هذا الجهاز", (int)1).show();
        }
    }

    protected void onActivityResult(int n, int n2, Intent intent) {
        super.onActivityResult(n, n2, intent);
        if (n != 42 || n2 != -1 || intent == null) {
            this.refreshCurrentPage();
            return;
        }
        ArrayList<Uri> arrayList = new ArrayList<Uri>();
        ClipData clipData = intent.getClipData();
        if (clipData != null) {
            for (int i = 0; i < clipData.getItemCount(); ++i) {
                Uri uri = clipData.getItemAt(i).getUri();
                if (uri == null) continue;
                arrayList.add(uri);
            }
        } else if (intent.getData() != null) {
            arrayList.add(intent.getData());
        }
        if (arrayList.isEmpty()) {
            this.refreshCurrentPage();
            return;
        }
        String string = this.pickingSlot;
        Toast.makeText((Context)this, (CharSequence)("جارٍ نسخ وسائط " + MainActivity.slotName(string) + "…"), (int)0).show();
        new Thread(() -> {
            ArrayList<String> copiedNames = new ArrayList<String>();
            ArrayList<String> displayNames = new ArrayList<String>();
            File file = Prefs.mediaDir((Context)this, string);
            long l = System.currentTimeMillis();
            for (int i = 0; i < arrayList.size(); ++i) {
                String string2;
                File file2;
                Uri uri = (Uri)arrayList.get(i);
                String string3 = null;
                try {
                    string3 = this.getContentResolver().getType(uri);
                }
                catch (Exception exception) {
                    // empty catch block
                }
                String string4 = this.displayName(uri, string3);
                String string5 = this.extensionFor(string3, string4);
                if (string5 == null || !this.copyUri(uri, file2 = new File(file, string2 = "media_" + l + "_" + i + string5))) continue;
                copiedNames.add(string2);
                displayNames.add(string4);
            }
            this.runOnUiThread(() -> {
                if (copiedNames.isEmpty()) {
                    Toast.makeText((Context)this, (CharSequence)"تعذّر نسخ الوسائط، جرّب ملفات أخرى", (int)1).show();
                    this.refreshCurrentPage();
                    return;
                }
                HashSet hashSet = new HashSet(copiedNames);
                File[] fileArray = file.listFiles();
                if (fileArray != null) {
                    for (File file2 : fileArray) {
                        if (hashSet.contains(file2.getName())) continue;
                        file2.delete();
                    }
                }
                Prefs.get((Context)this).edit().putString(Prefs.key(string, "files"), Prefs.join(copiedNames)).putString(Prefs.key(string, "names"), Prefs.join(displayNames)).putInt(Prefs.key(string, "index"), 0).putBoolean(Prefs.key(string, "manual_paused"), false).remove(Prefs.key(string, "saved_pos")).remove(Prefs.key(string, "saved_path")).putLong(Prefs.key(string, "last_switch"), System.currentTimeMillis()).apply();
                SlotPage slotPage = this.pageFor(string);
                this.stopPreviewVideo(slotPage);
                slotPage.image.setTag(null);
                slotPage.blurImage.setTag(null);
                this.refreshSlotPage(slotPage);
                String string2 = "lock".equals(string) ? "الشاشة الرئيسية" : "شاشة القفل";
                Toast.makeText((Context)this, (CharSequence)("تم اختيار " + copiedNames.size() + " من الوسائط لـ" + MainActivity.slotName(string) + " فقط — " + string2 + " لم تتغيّر"), (int)1).show();
            });
        }).start();
    }

    private String extensionFor(String string, String string2) {
        String[] stringArray;
        if (string != null) {
            switch (string.toLowerCase(Locale.US)) {
                case "video/mp4": {
                    return ".mp4";
                }
                case "video/quicktime": {
                    return ".mov";
                }
                case "video/webm": {
                    return ".webm";
                }
                case "video/x-matroska": {
                    return ".mkv";
                }
                case "video/3gpp": {
                    return ".3gp";
                }
                case "video/x-msvideo": {
                    return ".avi";
                }
                case "image/jpeg": {
                    return ".jpg";
                }
                case "image/png": {
                    return ".png";
                }
                case "image/webp": {
                    return ".webp";
                }
                case "image/gif": {
                    return ".gif";
                }
                case "image/heic": {
                    return ".heic";
                }
                case "image/heif": {
                    return ".heif";
                }
                case "image/avif": {
                    return ".avif";
                }
                case "image/bmp": {
                    return ".bmp";
                }
            }
            if (string.startsWith("video/")) {
                return ".mp4";
            }
            if (string.startsWith("image/")) {
                return ".jpg";
            }
            return null;
        }
        String string3 = string2 == null ? "" : string2.toLowerCase(Locale.US);
        for (String string4 : stringArray = new String[]{".mp4", ".mov", ".webm", ".mkv", ".3gp", ".avi", ".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".heif", ".avif", ".bmp"}) {
            if (!string3.endsWith(string4)) continue;
            return string4;
        }
        return null;
    }

    /*
     * Enabled aggressive exception aggregation
     */
    private boolean copyUri(Uri uri, File file) {
        try (InputStream inputStream = this.getContentResolver().openInputStream(uri);){
            boolean bl;
            FileOutputStream fileOutputStream;
            block16: {
                fileOutputStream = new FileOutputStream(file);
                if (inputStream != null) break block16;
                boolean bl2 = false;
                ((OutputStream)fileOutputStream).close();
                return bl2;
            }
            try {
                int n;
                byte[] byArray = new byte[65536];
                while ((n = inputStream.read(byArray)) > 0) {
                    ((OutputStream)fileOutputStream).write(byArray, 0, n);
                }
                fileOutputStream.flush();
                bl = file.length() > 0L;
            }
            catch (Throwable throwable) {
                try {
                    ((OutputStream)fileOutputStream).close();
                }
                catch (Throwable throwable2) {
                    throwable.addSuppressed(throwable2);
                }
                throw throwable;
            }
            ((OutputStream)fileOutputStream).close();
            return bl;
        }
        catch (Exception exception) {
            file.delete();
            return false;
        }
    }

    /*
     * Enabled aggressive block sorting
     * Enabled unnecessary exception pruning
     * Enabled aggressive exception aggregation
     */
    private String displayName(Uri uri, String string) {
        try (Cursor cursor = this.getContentResolver().query(uri, new String[]{"_display_name"}, null, null, null);){
            String string3;
            if (cursor != null && cursor.moveToFirst() && (string3 = cursor.getString(0)) != null && !string3.isEmpty()) {
                String string2 = string3;
                return string2;
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        if (string == null) return "فيديو";
        if (!string.startsWith("image/")) return "فيديو";
        return "صورة";
    }

    private void nextMedia(SlotPage slotPage) {
        String string = slotPage.slot;
        List<File> list = Prefs.playlistFiles((Context)this, string);
        if (list.size() < 2) {
            Toast.makeText((Context)this, (CharSequence)("اختر وسائط متعددة لـ" + MainActivity.slotName(string) + " أولًا حتى تتبدّل بينها"), (int)0).show();
            return;
        }
        int n = (Prefs.getIndex((Context)this, string) + 1) % list.size();
        Prefs.get((Context)this).edit().putInt(Prefs.key(string, "index"), n).putBoolean(Prefs.key(string, "manual_paused"), false).remove(Prefs.key(string, "saved_pos")).remove(Prefs.key(string, "saved_path")).putLong(Prefs.key(string, "last_switch"), System.currentTimeMillis()).apply();
        this.stopPreviewVideo(slotPage);
        slotPage.image.setTag(null);
        slotPage.blurImage.setTag(null);
        this.refreshSlotPage(slotPage);
        List<String> list2 = Prefs.playlistNames((Context)this, string);
        String string2 = n < list2.size() ? list2.get(n) : "";
        Toast.makeText((Context)this, (CharSequence)("الآن تعرض " + MainActivity.slotName(string) + ": " + string2), (int)0).show();
    }

    private void clearSlot(SlotPage slotPage) {
        String string = slotPage.slot;
        File file = Prefs.mediaDir((Context)this, string);
        File[] fileArray = file.listFiles();
        if (fileArray != null) {
            for (File file2 : fileArray) {
                file2.delete();
            }
        }
        Prefs.get((Context)this).edit().remove(Prefs.key(string, "files")).remove(Prefs.key(string, "names")).putInt(Prefs.key(string, "index"), 0).putBoolean(Prefs.key(string, "manual_paused"), false).remove(Prefs.key(string, "saved_pos")).remove(Prefs.key(string, "saved_path")).apply();
        this.stopPreviewVideo(slotPage);
        slotPage.image.setTag(null);
        slotPage.blurImage.setTag(null);
        this.refreshSlotPage(slotPage);
        Toast.makeText((Context)this, (CharSequence)("تم مسح وسائط " + MainActivity.slotName(string) + " فقط"), (int)0).show();
    }

    private void setAsWallpaper(String string) {
        this.releaseAllPreviews();
        Prefs.setPreviewSlot((Context)this, string);
        WallpaperActiveState wallpaperActiveState = this.wallpaperActiveState();
        if (wallpaperActiveState != null && wallpaperActiveState.supported && wallpaperActiveState.anyActive()) {
            this.showAlreadyActiveSheet(string);
            return;
        }
        if (!this.launchLiveWallpaperSetter(string)) {
            Toast.makeText((Context)this, (CharSequence)"افتح إعدادات الجهاز ← الخلفية ← الخلفيات الحية واختر «خلفية فيديو حية»", (int)1).show();
        }
    }

    private boolean launchLiveWallpaperSetter(String string) {
        this.releaseAllPreviews();
        Prefs.setPreviewSlot((Context)this, string);
        ComponentName componentName = new ComponentName((Context)this, VideoWallpaperService.class);
        Intent intent = new Intent("android.service.wallpaper.CHANGE_LIVE_WALLPAPER");
        intent.putExtra("android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT", (Parcelable)componentName);
        try {
            this.startActivity(intent);
            Toast.makeText((Context)this, (CharSequence)"اختر «الشاشتان معًا» إن ظهر الخيار", (int)1).show();
            return true;
        }
        catch (Exception exception) {
            try {
                this.startActivity(new Intent("android.service.wallpaper.LIVE_WALLPAPER_CHOOSER"));
                return true;
            }
            catch (Exception exception2) {
                return false;
            }
        }
    }

    private boolean openSystemWallpapers() {
        this.releaseAllPreviews();
        try {
            this.startActivity(Intent.createChooser((Intent)new Intent("android.intent.action.SET_WALLPAPER"), (CharSequence)"اختر خلفية"));
            return true;
        }
        catch (Exception exception) {
            try {
                this.startActivity(new Intent("android.service.wallpaper.LIVE_WALLPAPER_CHOOSER"));
                return true;
            }
            catch (Exception exception2) {
                Toast.makeText((Context)this, (CharSequence)"افتح إعدادات الجهاز ← الخلفية واختر «خلفية فيديو حية» من الخلفيات الحية", (int)1).show();
                return false;
            }
        }
    }

    private void showAlreadyActiveSheet(String string) {
        Dialog dialog = new Dialog((Context)this);
        dialog.requestWindowFeature(1);
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setBackground((Drawable)this.rounded(-1, 28));
        linearLayout.setPadding(this.dp(20), this.dp(20), this.dp(20), this.dp(16));
        linearLayout.addView((View)this.text("خلفيتك مفعّلة أصلًا", 20.0f, -16777216, true));
        TextView textView = this.text("أي تغيير ينطبق تلقائيًا دون إعادة تعيين، لهذا قد لا يُظهر النظام خيار الشاشتين مرة أخرى.", 15.0f, -12829629, false);
        textView.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 10));
        linearLayout.addView((View)textView);
        TextView textView2 = this.text("إعادة التعيين تُظهر الخلفية الافتراضية لحظيًا حتى تؤكد الاختيار. وسائطك وإعداداتك محفوظة.", 13.5f, -8762880, false);
        textView2.setBackground((Drawable)this.rounded(-3355, 16));
        textView2.setPadding(this.dp(14), this.dp(12), this.dp(14), this.dp(12));
        textView2.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, -2, 14));
        linearLayout.addView((View)textView2);
        Button button = this.capsuleButton("إعادة التعيين وإظهار خيار الشاشتين", -16745729, -1, true);
        button.setLayoutParams((ViewGroup.LayoutParams)this.lp(-1, this.dp(54), 18));
        button.setOnClickListener(view -> {
            dialog.dismiss();
            this.resetAndShowScreenChoice(string);
        });
        linearLayout.addView((View)button);
        Button button2 = this.capsuleButton("فتح خلفيات النظام", -1379329, -16745729, false);
        button2.setOnClickListener(view -> {
            dialog.dismiss();
            this.openSystemWallpapers();
        });
        linearLayout.addView((View)button2);
        Button button3 = this.capsuleButton("إلغاء", -855305, -12829629, false);
        button3.setOnClickListener(view -> dialog.dismiss());
        linearLayout.addView((View)button3);
        dialog.setContentView((View)linearLayout);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable((Drawable)new ColorDrawable(0));
            window.setLayout(this.getResources().getDisplayMetrics().widthPixels - this.dp(24), -2);
            window.setGravity(80);
            WindowManager.LayoutParams layoutParams = window.getAttributes();
            layoutParams.y = this.dp(12);
            window.setAttributes(layoutParams);
        }
        dialog.show();
    }

    private void resetAndShowScreenChoice(String string) {
        this.releaseAllPreviews();
        Prefs.setPreviewSlot((Context)this, string);
        try {
            WallpaperManager wallpaperManager = WallpaperManager.getInstance((Context)this);
            wallpaperManager.clear(3);
        }
        catch (Exception exception) {
            Toast.makeText((Context)this, (CharSequence)"تعذّرت إعادة ضبط الخلفية على هذا الجهاز — سنفتح خلفيات النظام كبديل", (int)1).show();
            this.openSystemWallpapers();
            this.refreshCurrentPage();
            return;
        }
        this.refreshCurrentPage();
        if (!this.launchLiveWallpaperSetter(string)) {
            Toast.makeText((Context)this, (CharSequence)"أُعيد ضبط الخلفية، لكن تعذّر فتح شاشة التعيين — سنفتح خلفيات النظام كبديل", (int)1).show();
            this.openSystemWallpapers();
        }
    }

    private class SlotPage {
        final String slot;
        LinearLayout root;
        FrameLayout previewFrame;
        VideoView video;
        MediaPlayer player;
        ImageView thumb;
        View dimOverlay;
        ImageView image;
        int previewGeneration = 0;
        String loadingPath;
        final List<TextView> filterChips = new ArrayList<TextView>();
        AnimatedSlider brightnessSlider;
        AnimatedSlider contrastSlider;
        AnimatedSlider saturationSlider;
        AnimatedSlider transparencySlider;
        ImageView blurImage;
        View blurDim;
        TextView placeholder;
        TextView soundChip;
        TextView pausedBadge;
        TextView playlistInfo;
        Button pickButton;
        Button nextButton;
        Button clearButton;
        Segmented scaleSeg;
        TextView scaleNote;
        Switch soundSwitch;
        TextView soundSubtitle;
        Switch testSoundSwitch;
        TextView testSoundSubtitle;
        Icons.IconView testSoundIcon;
        Segmented speedSeg;
        Segmented autoSeg;
        TextView statusInfo;
        int mediaW;
        int mediaH;

        SlotPage(String string) {
            this.slot = string;
        }
    }

    private class Segmented {
        final LinearLayout container;
        private final TextView[] items;

        Segmented(String[] stringArray, int n, OnSegmentChosen onSegmentChosen) {
            this.container = new LinearLayout((Context)MainActivity.this);
            this.container.setOrientation(0);
            this.container.setBackground((Drawable)MainActivity.this.rounded(-1842200, 11));
            this.container.setPadding(MainActivity.this.dp(3), MainActivity.this.dp(3), MainActivity.this.dp(3), MainActivity.this.dp(3));
            this.container.setLayoutParams((ViewGroup.LayoutParams)MainActivity.this.lp(-1, MainActivity.this.dp(n), 10));
            this.items = new TextView[stringArray.length];
            for (int i = 0; i < stringArray.length; ++i) {
                int n2 = i;
                TextView textView = new TextView((Context)MainActivity.this);
                textView.setText((CharSequence)stringArray[i]);
                textView.setTextSize(14.5f);
                textView.setGravity(17);
                textView.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -1, 1.0f));
                textView.setFocusable(true);
                textView.setContentDescription(stringArray[i]);
                textView.setOnClickListener(view -> {
                    this.setSelected(n2);
                    onSegmentChosen.onChosen(n2);
                });
                this.items[i] = textView;
                this.container.addView((View)textView);
            }
        }

        void setSelected(int n) {
            for (int i = 0; i < this.items.length; ++i) {
                boolean bl = i == n;
                this.items[i].setBackground(bl ? MainActivity.this.rounded(-1, 9) : null);
                this.items[i].setElevation(bl ? (float)MainActivity.this.dp(1) : 0.0f);
                this.items[i].setTextColor(bl ? -16777216 : -12829629);
                this.items[i].setTypeface(bl ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    private static interface OnSegmentChosen {
        public void onChosen(int var1);
    }

    private static class WallpaperActiveState {
        boolean supported = true;
        boolean homeActive = false;
        Boolean lockActive = null;

        private WallpaperActiveState() {
        }

        boolean anyActive() {
            return this.homeActive || Boolean.TRUE.equals(this.lockActive);
        }
    }
}
