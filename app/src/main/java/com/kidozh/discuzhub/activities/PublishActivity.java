package com.kidozh.discuzhub.activities;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Parcelable;
import android.preference.PreferenceManager;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;


import com.bumptech.glide.Glide;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.RequestOptions;
import com.kidozh.discuzhub.R;
import com.kidozh.discuzhub.activities.ui.uploadAttachment.UploadAttachmentDialogFragment;
import com.kidozh.discuzhub.hub.EditorDrafts;
import com.kidozh.discuzhub.hub.VoiceNote;

import com.kidozh.discuzhub.databinding.ActivityBbsPostThreadBinding;
import com.kidozh.discuzhub.databinding.ContentBbsPostThreadEditorBarBinding;
import com.kidozh.discuzhub.dialogs.PostThreadConfirmDialogFragment;
import com.kidozh.discuzhub.dialogs.PostThreadInsertLinkDialogFragment;
import com.kidozh.discuzhub.dialogs.PostThreadPasswordDialogFragment;
import com.kidozh.discuzhub.entities.Post;
import com.kidozh.discuzhub.entities.ThreadDraft;
import com.kidozh.discuzhub.entities.UploadAttachment;
import com.kidozh.discuzhub.entities.Discuz;
import com.kidozh.discuzhub.entities.Forum;
import com.kidozh.discuzhub.entities.User;
import com.kidozh.discuzhub.results.SecureInfoResult;
import com.kidozh.discuzhub.results.PostParameterResult;
import com.kidozh.discuzhub.utilities.EmotionInputHandler;
import com.kidozh.discuzhub.utilities.VibrateUtils;
import com.kidozh.discuzhub.utilities.bbsColorPicker;
import com.kidozh.discuzhub.utilities.ConstUtils;
import com.kidozh.discuzhub.utilities.bbsParseUtils;
import com.kidozh.discuzhub.utilities.SmileyPicker;
import com.kidozh.discuzhub.utilities.URLUtils;
import com.kidozh.discuzhub.utilities.NetworkUtils;
import com.kidozh.discuzhub.utilities.TimeDisplayUtils;
import com.kidozh.discuzhub.viewModels.PostThreadViewModel;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;


import es.dmoral.toasty.Toasty;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import static com.kidozh.discuzhub.utilities.CharsetUtils.EncodeStringByCharset;
import static java.text.DateFormat.getDateTimeInstance;

public class PublishActivity extends BaseStatusActivity implements View.OnClickListener,
        PostThreadConfirmDialogFragment.ConfirmDialogListener,
        PostThreadPasswordDialogFragment.NoticeDialogListener,
        PostThreadInsertLinkDialogFragment.NoticeDialogListener {
    private static String TAG = PublishActivity.class.getSimpleName();
    
    private EmotionInputHandler handler;

    private String fid,forumName, uploadHash, formHash;
    Map<String,String> threadCategoryMapper = new HashMap<>();
    private ProgressDialog uploadDialog;
    private User bbsPersonInfo;

    Uri curOutputFileUri;
    String curOutputFilePath;

    Forum forum;
    private bbsColorPicker myColorPicker;
    private SmileyPicker smileyPicker;
    //private bbsThreadDraft threadDraft;


    private PostThreadViewModel postThreadViewModel;
    int postType = 0, tid;
    String replyMessage = "";
    Post replyPost = null;



    ActivityBbsPostThreadBinding binding;
    ContentBbsPostThreadEditorBarBinding editorBarBinding;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityBbsPostThreadBinding.inflate(getLayoutInflater());
        editorBarBinding = binding.bbsPostThreadEditorBar;
        setContentView(binding.getRoot());

        postThreadViewModel = new ViewModelProvider(this).get(PostThreadViewModel.class);
        configureIntentData();
        if (isFinishing()) return;
        configureToolbar();
        configureClient();
        bindViewModel();

        //binding.bbsPostThreadEditBarLinearLayout = (HorizontalScrollView) binding.bbsPostThreadEditorBar;

        if (threadCategoryMapper == null){
            binding.bbsPostThreadCateSpinner.setVisibility(View.GONE);
        }
        else {
            configureSpinner(threadCategoryMapper);
        }

        configureEditBar();
        configureInputHandler();
        configureEditTools();
        configureSyncDraft();
        voice = new VoiceNote(this, editorBarBinding.voiceNote, postThreadViewModel.bbsThreadDraftMutableLiveData.getValue(), this::draftChanged);
        if (!isAPostReply() && user != null && fid != null && fid.matches("[1-9][0-9]{0,8}")) {
            poll = new com.kidozh.discuzhub.hub.PollEditor(this, editorBarBinding.pollOptions,
                    new com.kidozh.discuzhub.hub.DiscuzApi(discuz, user.uid, client), Integer.parseInt(fid),
                    postThreadViewModel.bbsThreadDraftMutableLiveData.getValue(), this::draftChanged);
        }
        com.kidozh.discuzhub.hub.PostInteractionsKt.enableMentions(this, binding.bbsPostThreadMessage);



    }

    private boolean isAPostReply(){
        return postType == ConstUtils.TYPE_POST_REPLY;
    }

    private void configureIntentData(){
        Intent intent = getIntent();
        forum = intent.getParcelableExtra(ConstUtils.PASS_FORUM_THREAD_KEY);
        discuz = (Discuz) intent.getSerializableExtra(ConstUtils.PASS_BBS_ENTITY_KEY);
        user = (User) intent.getSerializableExtra(ConstUtils.PASS_BBS_USER_KEY);
        if(intent.getSerializableExtra(ConstUtils.PASS_THREAD_CATEGORY_KEY) !=null){
            threadCategoryMapper = (Map<String, String>) intent.getSerializableExtra(ConstUtils.PASS_THREAD_CATEGORY_KEY);
        }
        else{
            threadCategoryMapper = new HashMap<>();
        }

        // check if it comes from draft box
        ThreadDraft threadDraft = (ThreadDraft) intent.getSerializableExtra(ConstUtils.PASS_THREAD_DRAFT_KEY);
        ThreadDraft retained = postThreadViewModel.bbsThreadDraftMutableLiveData.getValue();
        if (retained != null) threadDraft = retained;
        if (threadDraft != null) {
            if (threadDraft.belongBBSId != discuz.getId() ||
                    (threadDraft.ownerUid != null && threadDraft.ownerUid != (user == null ? 0 : user.uid))) {
                finish();
                return;
            }
            postThreadViewModel.bbsThreadDraftMutableLiveData.setValue(threadDraft);
            if (retained == null) postThreadViewModel.uploadAttachmentListLiveData.setValue(EditorDrafts.files(threadDraft));
            String category = EditorDrafts.category(threadDraft);
            if (category != null && threadCategoryMapper.isEmpty()) threadCategoryMapper.put(category, threadDraft.typeName);
        }
        URLUtils.setBBS(discuz);
        // check the type
        postType = intent.getIntExtra(ConstUtils.PASS_POST_TYPE,0);
        replyMessage = intent.getStringExtra(ConstUtils.PASS_POST_MESSAGE);
        replyPost = (Post) intent.getSerializableExtra(ConstUtils.PASS_REPLY_POST);
        tid = intent.getIntExtra("tid",-1);
        if(isAPostReply() && tid <= 0){
            finish();
            return;
        }

        if(threadDraft!=null){
            binding.bbsPostThreadSubjectEditText.setText(threadDraft.subject);
            binding.bbsPostThreadMessage.setText(threadDraft.content);
        }
        else if(replyMessage !=null){
            binding.bbsPostThreadMessage.setText(replyMessage);
        }

        if(isAPostReply()){
            binding.bbsPostThreadCateSpinner.setVisibility(View.GONE);
            binding.bbsPostThreadSubjectEditText.setVisibility(View.GONE);
            editorBarBinding.actionSetPassword.setVisibility(View.GONE);
        }

        fid = intent.getStringExtra("fid");

        postThreadViewModel.setBBSInfo(discuz, user,fid);
        forumName = intent.getStringExtra("fid_name");

    }

    private void configureClient(){
        client = NetworkUtils.getPreferredClientWithCookieJarByUser(this, user).newBuilder().followRedirects(false).build();
    }

    private void bindViewModel(){
        postThreadViewModel.getThreadPostParameterResultMutableLiveData().observe(this, new Observer<PostParameterResult>() {
            @Override
            public void onChanged(PostParameterResult postParameterResult) {
                if(postParameterResult !=null && user != null && postParameterResult.permissionVariables.getMember_uid() == user.uid){
                    bbsPersonInfo = postParameterResult.permissionVariables.getUserBriefInfo();
                    formHash = postParameterResult.permissionVariables.formHash;
                    voice.update(postParameterResult.permissionVariables.allowPerm);
                    uploadHash = postParameterResult.permissionVariables.allowPerm.uploadHash;
                    editorBarBinding.actionInsertPhoto.setVisibility(View.VISIBLE);
                    editorBarBinding.actionUploadAttachment.setVisibility(View.VISIBLE);
                }
                else {
                    formHash = null;
                    voice.update(null);
                    editorBarBinding.actionInsertPhoto.setVisibility(View.GONE);
                    editorBarBinding.actionUploadAttachment.setVisibility(View.GONE);
                }

            }
        });

        postThreadViewModel.bbsThreadDraftMutableLiveData.observe(this, new Observer<ThreadDraft>() {
            @Override
            public void onChanged(ThreadDraft ThreadDraft) {
                if(ThreadDraft !=null){
                    // password rendering
                    String password = ThreadDraft.password;
                    if(!TextUtils.isEmpty(password)){
                        editorBarBinding.actionSetPassword.setImageResource(R.drawable.ic_thread_password_24px);
                    }
                    else {
                        editorBarBinding.actionSetPassword.setImageResource(R.drawable.ic_thread_lock_open_24px);
                    }
                }
            }
        });

        postThreadViewModel.uploadAttachmentErrorStringLiveData.observe(this, new Observer<String>() {
            @Override
            public void onChanged(String s) {
                if(!s.equals("")){
                    Toasty.error(getApplication(),s,Toast.LENGTH_LONG).show();
                }
            }
        });

        // for secure reason
        postThreadViewModel.getSecureInfoResultMutableLiveData().observe(this, new Observer<SecureInfoResult>() {
            @Override
            public void onChanged(SecureInfoResult secureInfoResult) {
                if(secureInfoResult !=null){
                    if(secureInfoResult.captchaUrl(discuz.base_url) == null){
                        // don't need a code
                        binding.bbsPostCaptchaEditText.setVisibility(View.GONE);
                        binding.bbsPostCaptchaImageview.setVisibility(View.GONE);
                    }
                    else {
                        binding.bbsPostCaptchaEditText.setVisibility(View.VISIBLE);
                        binding.bbsPostCaptchaImageview.setVisibility(View.VISIBLE);
                        binding.bbsPostCaptchaImageview.setImageDrawable(getDrawable(R.drawable.ic_captcha_placeholder_24px));
                        // need a captcha
                        String captchaURL = secureInfoResult.captchaUrl(discuz.base_url);
                        String captchaImageURL = URLUtils.getSecCodeImageURL(discuz, secureInfoResult.secureVariables.secHash);
                        // load it
                        if(captchaURL == null){
                            return;
                        }
                        Request captchaRequest = new Request.Builder()
                                .url(captchaURL)
                                .build();
                        // get first
                        client.newCall(captchaRequest).enqueue(new Callback() {
                            @Override
                            public void onFailure(Call call, IOException e) {

                            }

                            @Override
                            public void onResponse(Call call, Response response) throws IOException {
                                if (response.isSuccessful() && response.body() != null) {
                                    // get the session


                                    binding.bbsPostCaptchaImageview.post(new Runnable() {
                                        @Override
                                        public void run() {

                                            OkHttpUrlLoader.Factory factory = new OkHttpUrlLoader.Factory((Call.Factory) client);
                                            Glide.get(getApplication()).getRegistry().replace(GlideUrl.class, InputStream.class,factory);

                                            // forbid cache captcha
                                            RequestOptions options = new RequestOptions()
                                                    .fitCenter()
                                                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                                                    .placeholder(R.drawable.ic_captcha_placeholder_24px)
                                                    .error(R.drawable.ic_post_status_warned_24px);
                                            GlideUrl pictureGlideURL = new GlideUrl(captchaImageURL,
                                                    new LazyHeaders.Builder()
                                                            .addHeader("Referer",captchaURL)
                                                            .build()
                                            );

                                            Glide.with(getApplication())
                                                    .load(pictureGlideURL)
                                                    .apply(options)
                                                    .into(binding.bbsPostCaptchaImageview);
                                        }
                                    });

                                }

                            }
                        });
                    }

                }
                else {
                    // don't know the situation
                    binding.bbsPostCaptchaEditText.setVisibility(View.GONE);
                    binding.bbsPostCaptchaImageview.setVisibility(View.GONE);
                }
            }
        });

        // captcha
        binding.bbsPostCaptchaImageview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // update it
                postThreadViewModel.getSecureInfo();
            }
        });

    }

    private void configureInputHandler(){
        handler = new EmotionInputHandler(binding.bbsPostThreadMessage, (enable, s) -> {

        });
    }

    private void configureEditBar(){
        for (int i = 0; i < editorBarBinding.bbsPostThreadEditBarLinearLayout.getChildCount(); i++) {
            View c = editorBarBinding.bbsPostThreadEditBarLinearLayout.getChildAt(i);
            if (c instanceof ImageView) {
                c.setOnClickListener(this);
            }
        }
        myColorPicker = new bbsColorPicker(this);
        myColorPicker.setListener((pos, v, color) -> handleInsert("[color=" + color + "][/color]"));

        editorBarBinding.actionSetPassword.setOnClickListener(view -> {
            // trigger dialog
            if(isAPostReply()){
                Toasty.warning(getApplicationContext(),getString(R.string.reply_password_not_set),Toast.LENGTH_SHORT).show();
                return;
            }
            ThreadDraft threadDraft = postThreadViewModel.bbsThreadDraftMutableLiveData.getValue();
            if(threadDraft !=null){
                PostThreadPasswordDialogFragment postThreadPasswordDialogFragment = new PostThreadPasswordDialogFragment(threadDraft.password);
                postThreadPasswordDialogFragment.show(getSupportFragmentManager(),PostThreadPasswordDialogFragment.class.getSimpleName());
            }

        });

        editorBarBinding.actionUploadAttachment.setOnClickListener(view ->{

            UploadAttachmentDialogFragment uploadAttachmentDialogFragment = UploadAttachmentDialogFragment.newInstance(postThreadViewModel);
            uploadAttachmentDialogFragment.show(getSupportFragmentManager(),UploadAttachmentDialogFragment.class.getSimpleName());
        });
    }

    private void configureSpinner(Map<String,String> threadTypeMapper){
        List<String> threadTypeNames = new ArrayList<String>();
        Iterator<Map.Entry<String, String>> keys = threadTypeMapper.entrySet().iterator();
        while (keys.hasNext()){
            Map.Entry<String, String> entry = keys.next();

            String key = entry.getKey();

            String value = entry.getValue();
            threadTypeNames.add(value);

        }

        ArrayAdapter<String> arrayAdapter = new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,threadTypeNames);
        binding.bbsPostThreadCateSpinner.setAdapter(arrayAdapter);
        //binding.bbsPostThreadCateSpinner.setOnItemClickListener(this);
    }

    private void handleInsert(String s) {
        int start = binding.bbsPostThreadMessage.getSelectionStart();
        int end = binding.bbsPostThreadMessage.getSelectionEnd();
        int p = s.indexOf("[/");//相对于要插入的文本光标所在位置

        Editable edit = binding.bbsPostThreadMessage.getEditableText();//获取EditText的文字

        if (start < 0 || start >= edit.length()) {
            edit.append(s);
        } else if (start != end && start > 0 && start < end && p > 0) {
            edit.insert(start, s.substring(0, p));//插入bbcode标签开始部分
            end = end + p;
            edit.insert(end, s.substring(p));//插入bbcode标签结束部分
            p = end - start;
        } else {
            edit.insert(start, s);//光标所在位置插入文字
        }

        if (p > 0) {
            binding.bbsPostThreadMessage.setSelection(start + p);
        }
    }

    @Override
    public void onClick(final View view) {
        int id = view.getId();
        if (id == R.id.action_bold) {
            handleInsert("[b][/b]");
        } else if (id == R.id.action_italic) {
            handleInsert("[i][/i]");
        } else if (id == R.id.action_quote) {
            handleInsert("[quote][/quote]");
        } else if (id == R.id.action_color_text) {
            myColorPicker.showAsDropDown(view, 0, 10);
        } else if (id == R.id.action_emotion) {

            ((ImageView) view).setColorFilter(R.color.colorAccent);
            smileyPicker.showAsDropDown(view, 0, 10);
            smileyPicker.setOnDismissListener(() -> ((ImageView) view).setImageResource(R.drawable.ic_edit_emoticon_24dp));
        } else if (id == R.id.action_insert_photo) {
            if (TextUtils.isEmpty(uploadHash)) {
                Toasty.error(PublishActivity.this, getString(R.string.bbs_post_thread_cannot_upload_picture), Toast.LENGTH_SHORT).show();
            } else {
                startActivityForResult(getPickImageChooserIntent(), ConstUtils.REQUEST_CODE_PICK_A_PICTURE);
            }
        } else if (id == R.id.action_insert_link) {
            PostThreadInsertLinkDialogFragment fragment = new PostThreadInsertLinkDialogFragment();
            fragment.show(getSupportFragmentManager(),PostThreadPasswordDialogFragment.class.getSimpleName());
        }

    }

    private VoiceNote voice;
    private com.kidozh.discuzhub.hub.PollEditor poll;
    private boolean autoSave, dirty, sent;
    private final Runnable pendingSave = () -> saveDraft(false);

    private void configureSyncDraft() {
        autoSave = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(getString(R.string.preference_key_auto_post_backup), true);
        if (postThreadViewModel.bbsThreadDraftMutableLiveData.getValue() == null) {
            ThreadDraft initial = new ThreadDraft("", "", new Date(), discuz.getId(), fid, forumName, "0", "", "");
            initial.replyTid = isAPostReply() ? tid : null;
            postThreadViewModel.bbsThreadDraftMutableLiveData.setValue(initial);
        }
        if (autoSave) binding.bbsPostThreadBackupInfoTextview.setText(R.string.bbs_thread_auto_backup_start);
        else {
            binding.bbsPostThreadBackupInfoTextview.setVisibility(View.GONE);
            binding.bbsPostThreadBackupIcon.setVisibility(View.GONE);
        }
        TextWatcher changes = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) { draftChanged(); }
        };
        binding.bbsPostThreadMessage.addTextChangedListener(changes);
        binding.bbsPostThreadSubjectEditText.addTextChangedListener(changes);
        List<UploadAttachment> initialFiles = postThreadViewModel.uploadAttachmentListLiveData.getValue();
        postThreadViewModel.uploadAttachmentListLiveData.observe(this, files -> {
            if (files != initialFiles) draftChanged();
        });
        if (!TextUtils.isEmpty(replyMessage)) draftChanged();
    }

    private void draftChanged() {
        dirty = true;
        binding.getRoot().removeCallbacks(pendingSave);
        if (autoSave && !sent) binding.getRoot().postDelayed(pendingSave, 650);
    }

    private ThreadDraft readEditor() {
        ThreadDraft draft = postThreadViewModel.bbsThreadDraftMutableLiveData.getValue();
        draft.ownerUid = user == null ? 0 : user.uid;
        draft.subject = binding.bbsPostThreadSubjectEditText.getText().toString();
        draft.content = binding.bbsPostThreadMessage.getText().toString();
        draft.lastUpdateAt = new Date();
        String typeId = null;
        int position = binding.bbsPostThreadCateSpinner.getSelectedItemPosition();
        if (!isAPostReply() && position >= 0 && position < threadCategoryMapper.size()) {
            typeId = new ArrayList<>(threadCategoryMapper.keySet()).get(position);
            draft.typeid = String.valueOf(position);
            draft.typeName = threadCategoryMapper.get(typeId);
        }
        draft.editorData = EditorDrafts.encode(replyPost, postThreadViewModel.uploadAttachmentListLiveData.getValue(), typeId);
        if (poll != null) draft.editorData = poll.store(draft.editorData);
        return draft;
    }

    private void saveDraft(boolean explicit) {
        binding.getRoot().removeCallbacks(pendingSave);
        if (sent) return;
        ThreadDraft draft = readEditor();
        dirty = false;
        if (!explicit && draft.getId() == 0 && !draft.editorData.contains("\"poll\"") && draft.subject.trim().isEmpty() && draft.content.trim().isEmpty()
                && draft.voiceClip == null && postThreadViewModel.uploadAttachmentListLiveData.getValue().isEmpty()) return;
        String stamp = getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault()).format(draft.lastUpdateAt);
        EditorDrafts.save(this, draft, ok -> {
            if (!ok) dirty = true;
            String info = ok ? getString(R.string.bbs_thread_auto_backup_updated_time_template, stamp) : getString(R.string.draft_failed);
            binding.bbsPostThreadBackupInfoTextview.setText(info);
            if (explicit || !ok) Toast.makeText(this, info, Toast.LENGTH_SHORT).show();
        });
    }

    @Override protected void onPause() {
        if (autoSave && dirty && !sent) saveDraft(false);
        super.onPause();
    }

    @Override
    public void onPasswordSubmit(String password) {
        ThreadDraft threadDraft = postThreadViewModel.bbsThreadDraftMutableLiveData.getValue();
        if(threadDraft !=null){
            threadDraft.password = password;
            draftChanged();
            postThreadViewModel.bbsThreadDraftMutableLiveData.postValue(threadDraft);
        }
        else {
            Toasty.error(this, getString(R.string.bbs_post_thread_unprepared), Toast.LENGTH_SHORT).show();
            VibrateUtils.vibrateForError(this);
        }

    }

    @Override
    public void onPositveBtnClicked(boolean notify) {
        receiveReplies = notify;
        submitOnce();
    }

    @Override
    public void onLinkSubmit(String link) {
        handleInsert("[url="+link+"][/url]");
    }


    private void configureEditTools(){
        myColorPicker = new bbsColorPicker(this);
        smileyPicker = new SmileyPicker(this, discuz);
        smileyPicker.setListener((str,a)->{
            String decodeStr = str.replace("/","")
                    .replace("\\","");
            handler.insertSmiley(decodeStr,a);
        });
        Spinner setSize = findViewById(R.id.action_text_size);
        setSize.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                //[size=7][/size]
                if (binding.bbsPostThreadMessage == null || (binding.bbsPostThreadMessage.getText().length() <= 0 && i == 0)) {
                    return;
                }
                handleInsert("[size=" + (i + 1) + "][/size]");
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {

            }
        });

        myColorPicker.setListener((pos, v, color) -> handleInsert("[color=" + color + "][/color]"));

        handler = new EmotionInputHandler(binding.bbsPostThreadMessage, (enable, s) -> {

        });
    }

    private Uri lastFile;

    private Uri getCaptureImageOutputUri() {
        String timeStamp = getDateTimeInstance().format(new Date());
        String imageFileName = getString(R.string.bbs_post_image_name,timeStamp);
        File storageDir = getExternalCacheDir();
        Uri outputFileUri = null;
        if (storageDir != null) {
            File image = null;
            try {
                image = File.createTempFile(imageFileName, ".jpg", storageDir);
                curOutputFilePath = image.getAbsolutePath();
            } catch (IOException e) {
                e.printStackTrace();
            }
            outputFileUri = Uri.fromFile(image);
        }
        lastFile = outputFileUri;
        return outputFileUri;
    }

    public Intent getPickImageChooserIntent() {
        // Determine Uri of camera image to save.

        Uri outputFileUri = getCaptureImageOutputUri();
        curOutputFileUri = outputFileUri;
        List<Intent> allIntents = new ArrayList<>();
        PackageManager packageManager = getPackageManager();

        // collect all camera intents
        Intent captureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        List<ResolveInfo> listCam = packageManager.queryIntentActivities(captureIntent, 0);
        for (ResolveInfo res : listCam) {
            Intent intent = new Intent(captureIntent);
            intent.setComponent(new ComponentName(res.activityInfo.packageName, res.activityInfo.name));
            intent.setPackage(res.activityInfo.packageName);
            // to get raw picture
            if (outputFileUri != null) {
                curOutputFileUri = outputFileUri;
                intent.putExtra(MediaStore.EXTRA_OUTPUT, outputFileUri);
            }
            allIntents.add(intent);
        }

        // collect all gallery intents
        Intent galleryIntent = new Intent(Intent.ACTION_GET_CONTENT);
        galleryIntent.setType("image/*");
        List<ResolveInfo> listGallery = packageManager.queryIntentActivities(galleryIntent, 0);
        for (ResolveInfo res : listGallery) {
            Intent intent = new Intent(galleryIntent);
            intent.setComponent(new ComponentName(res.activityInfo.packageName, res.activityInfo.name));
            intent.setPackage(res.activityInfo.packageName);
            allIntents.add(intent);
        }

        // the main intent is the last in the list (fucking android) so pickup the useless one
        Intent mainIntent = allIntents.get(allIntents.size() - 1);
        for (Intent intent : allIntents) {
            if ("com.android.documentsui.DocumentsActivity".equals(intent.getComponent().getClassName())) {
                mainIntent = intent;
                break;
            }
        }
        allIntents.remove(mainIntent);

        // Create a chooser from the main intent
        Intent chooserIntent = Intent.createChooser(mainIntent, getString(R.string.bbs_post_thread_choose_a_picture));

        // Add all other intents
        chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, allIntents.toArray(new Parcelable[allIntents.size()]));

        return chooserIntent;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode == Activity.RESULT_OK && requestCode == ConstUtils.REQUEST_CODE_PICK_A_PICTURE) {
            Bitmap bitmap = null;
            if (getPickImageResultUri(data) != null) {
                Uri picUri = getPickImageResultUri(data);
                try {
                    bitmap = MediaStore.Images.Media.getBitmap(this.getContentResolver(), picUri);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            } else {
                if(data!=null && data.hasExtra("data")){

                    // bitmap = (Bitmap) data.getExtras().get("data");
                    bitmap = data.getParcelableExtra("data");
                }
                else {
                    if(curOutputFilePath !=null){
                        try{
                            FileInputStream mFis = new FileInputStream(curOutputFilePath);
                            //通过输入流得到bitmap
                            bitmap = BitmapFactory.decodeStream(mFis);
                            mFis.close();
                        }
                        catch (Exception e){
                            e.printStackTrace();
                        }
                    }




                }

            }
            if (bitmap != null) {
                uploadImage(bitmap);
            }
        }
        else if(resultCode == Activity.RESULT_OK && requestCode == ConstUtils.REQUEST_CODE_UPLOAD_ATTACHMENT){
            if (data != null && data.getData() != null) {
                PostParameterResult params = postThreadViewModel.getThreadPostParameterResultMutableLiveData().getValue();
                if (params != null && user != null && params.permissionVariables.getMember_uid() == user.uid)
                    com.kidozh.discuzhub.hub.EditorUpload.attach(postThreadViewModel, client,
                            URLUtils.getSWFUploadAttachmentUrl(discuz, fid), user.uid, uploadHash, data.getData());
            }
        }
    }

    private void uploadImage(Bitmap bitmap) {

        new uploadImageTask(this,bitmap).execute();
    }


    private Bitmap returnBitmap = null;

    private class uploadImageTask extends AsyncTask<Bitmap, String, String> {
        Context context;
        Request request;
        Bitmap bitmap;

        uploadImageTask(Context context, Bitmap bitmap){
            this.context = context;
            this.bitmap = bitmap;
        }

        @Override
        protected void onPreExecute() {
            super.onPreExecute();
            uploadDialog = new ProgressDialog(this.context);
            uploadDialog.setTitle(getString(R.string.bbs_thread_uploading_files));
            uploadDialog.setMessage(getString(R.string.bbs_thread_uploading_picture));
            uploadDialog.setCancelable(false);
            uploadDialog.show();

            byte[] bytes = bitmap2Bytes(bitmap);
            returnBitmap = bitmap;
            // generate file
            RequestBody fileBody = RequestBody.create(MediaType.parse("image/jpg"), bytes);

            String currentTimeString = TimeDisplayUtils.getLocalePastTimeString(context, new Date());

            MultipartBody multipartBody = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("Filedata",String.format("DH_upload_%s.jpg",currentTimeString),fileBody)
                    .addFormDataPart("uid",String.valueOf(bbsPersonInfo.uid))
                    .addFormDataPart("hash",uploadHash)
                    .build();



            request = new Request.Builder()
                    .url(URLUtils.getUploadImageUrl(discuz))
                    .post(multipartBody)
                    .build();
        }

        @Override
        protected String doInBackground(Bitmap... bitmaps) {
            try (Response response = client.newCall(request).execute()) {
                return response.isSuccessful() && response.body() != null ? response.body().string() : null;
            }
            catch (Exception e){
                e.printStackTrace();
                return null;
            }
        }


        public int px2dip(int pxValue)
        {
            final float scale = Resources.getSystem().getDisplayMetrics().density;
            return (int) (pxValue / scale + 0.5f);
        }


        public int dip2px(float dipValue)
        {
            final float scale = Resources.getSystem().getDisplayMetrics().density;
            return (int) (dipValue * scale + 0.5f);
        }


        @Override
        protected void onPostExecute(String s) {
            Map<String, String> uploadImageErrors = new HashMap<String, String>() {{
                put("-1", "内部服务器错误");
                put("0", "上传成功");
                put("1", "不支持此类扩展名");
                put("2", "服务器限制无法上传那么大的附件");
                put("3", "用户组限制无法上传那么大的附件");
                put("4", "不支持此类扩展名");
                put("5", "文件类型限制无法上传那么大的附件");
                put("6", "今日您已无法上传更多的附件");
                put("7", "请选择图片文件");
                put("8", "附件文件无法保存");
                put("9", "没有合法的文件被上传");
                put("10", "非法操作");
                put("11", "今日您已无法上传那么大的附件");
            }};
            uploadDialog.dismiss();

            if(s != null && (!TextUtils.isEmpty(s)) && s.contains("|")){
                // parse DISCUZUPLOAD|0|291730|1|0
                String[] spiltInfo = s.split("\\|");
                if(spiltInfo[0].contains("DISCUZUPLOAD") && "0".equals(spiltInfo[1])){

                    String aid = spiltInfo[2];
                    handler.insertImage(aid, new BitmapDrawable(getResources(), returnBitmap),
                            binding.bbsPostThreadMessage.getWidth() - dip2px( 16));
                    Toasty.success(context,context.getString(R.string.bbs_thread_upload_files_successful),Toast.LENGTH_LONG).show();
                }
                else {
                    String resCode = spiltInfo[1];
                    Toasty.error(context,uploadImageErrors.get(resCode).toString(),Toast.LENGTH_LONG).show();
                    if(resCode.equals("2")||resCode.equals("3")){
                        int splitLength = spiltInfo.length;
                        String maxByteString = spiltInfo[splitLength-1];
                        int maxByte = Integer.parseInt(maxByteString);
                        Toasty.error(context,uploadImageErrors.get(resCode)+String.format("(%s K)",maxByte/1024),Toast.LENGTH_LONG).show();
                    }
                }

            }
            else {
                Toasty.error(context,context.getString(R.string.bbs_thread_upload_files_failed),Toast.LENGTH_SHORT).show();
            }


        }
    }


    public static byte[] bitmap2Bytes(Bitmap bm) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 100, baos);
        return baos.toByteArray();
    }

    public Uri getPickImageResultUri(Intent data) {
        boolean isCamera = true;
        if (data != null) {
            String action = data.getAction();
            isCamera = action != null && action.equals(MediaStore.ACTION_IMAGE_CAPTURE);
        }
        return isCamera ? lastFile : data.getData();
    }

    private void configureToolbar(){
        setSupportActionBar(binding.toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(true);
        getSupportActionBar().setTitle(getString(R.string.bbs_post_thread));
        getSupportActionBar().setSubtitle(forumName);
        if(isAPostReply()){
            if(replyPost !=null){
                getSupportActionBar().setTitle(getString(R.string.reply_post_title,replyPost.author,replyPost.pid));
                getSupportActionBar().setSubtitle(replyPost.message);
            }
            else {
                getSupportActionBar().setTitle(getString(R.string.bbs_reply_thread));
                getSupportActionBar().setSubtitle("# "+tid);
            }

        }


    }

    private Boolean checkIfThreadCanBePosted(){
        if(TextUtils.isEmpty(formHash) || TextUtils.isEmpty(fid) || !fid.matches("[1-9][0-9]{0,8}")){
            return false;
        }
        else if(!isAPostReply() && TextUtils.isEmpty(binding.bbsPostThreadSubjectEditText.getText().toString().trim())){
            return false;
        }
        else {
            return true;
        }
    }

    private boolean needCaptcha(){
        if(postThreadViewModel == null
                || postThreadViewModel.getSecureInfoResultMutableLiveData().getValue()==null
                || postThreadViewModel.getSecureInfoResultMutableLiveData().getValue().captchaUrl(discuz.base_url)==null){
            return false;
        }
        else {
            return true;
        }
    }




    private boolean submitting;
    private boolean receiveReplies = true;

    private void setEditing(boolean enabled) {
        binding.bbsPostThreadSubjectEditText.setEnabled(enabled);
        binding.bbsPostThreadMessage.setEnabled(enabled);
        binding.bbsPostThreadCateSpinner.setEnabled(enabled);
        for (int i = 0; i < editorBarBinding.bbsPostThreadEditBarLinearLayout.getChildCount(); i++) {
            editorBarBinding.bbsPostThreadEditBarLinearLayout.getChildAt(i).setEnabled(enabled);
        }
    }

    private void submitOnce() {
        if (submitting) return;
        PostParameterResult params = postThreadViewModel.getThreadPostParameterResultMutableLiveData().getValue();
        if (params == null) return;
        PostParameterResult.AllowPermission permissions = params.permissionVariables.allowPerm;
        Boolean allowed = isAPostReply() ? permissions.getAllowReply() : permissions.getAllowPost();
        if (Boolean.FALSE.equals(allowed) || user == null || params.permissionVariables.getMember_uid() != user.uid) {
            boolean zh = "zh".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
            Toasty.warning(this, zh ? "请检查当前账号和版块发帖权限" : "Check your account and posting permissions", Toast.LENGTH_LONG).show();
            return;
        }
        SecureInfoResult verification = postThreadViewModel.getSecureInfoResultMutableLiveData().getValue();
        com.kidozh.discuzhub.hub.SecurityAnswer.prompt(this, verification, answer -> {
            if (submitting || verification != postThreadViewModel.getSecureInfoResultMutableLiveData().getValue()) return;
            if (params != postThreadViewModel.getThreadPostParameterResultMutableLiveData().getValue()) return;
            submitting = true;
            if (autoSave) saveDraft(false);
            setEditing(false);
            new publishThreadTask(answer).execute();
        });
    }

    private class publishThreadTask extends AsyncTask<Void,Void,String>{
        private final com.kidozh.discuzhub.hub.SecurityAnswer challenge;

        publishThreadTask(com.kidozh.discuzhub.hub.SecurityAnswer challenge) {
            this.challenge = challenge;
        }
        private byte[] voiceClip;
        private PostParameterResult.AllowPermission settings;
        private boolean voiceFailed, pollFailed;
        Request request;

        @Override
        protected void onPreExecute() {
            super.onPreExecute();
            // need typeid
            int selectPos = binding.bbsPostThreadCateSpinner.getSelectedItemPosition();
            List<String> threadCategoryKeys = new ArrayList<>(threadCategoryMapper.keySet());



            String subject = binding.bbsPostThreadSubjectEditText.getText().toString();
            String message = binding.bbsPostThreadMessage.getText().toString();

            FormBody.Builder formBody = new FormBody.Builder();
            List<String> aids = com.kidozh.discuzhub.hub.EditorUpload.imageIds(message);
            // check password
            ThreadDraft threadDraft = postThreadViewModel.bbsThreadDraftMutableLiveData.getValue();
            voiceClip = threadDraft.voiceClip;
            settings = postThreadViewModel.getThreadPostParameterResultMutableLiveData().getValue().permissionVariables.allowPerm;
            String password;
            if(threadDraft == null){
                password = "";
            }
            else {
                password = threadDraft.password;
            }

            if(!TextUtils.isEmpty(password)){
                message += String.format(Locale.US,"[password]%s[/password]",password);
            }
            if(!isAPostReply()){
                formBody.add("topicsubmit", "yes");
                formBody.add("allownoticeauthor", receiveReplies ? "1" : "0");
            }

            // encoding

            formBody
                    .add("formhash",formHash)
                    .add("usesig","1")
                    ;
            switch (getCharsetType()){
                case CHARSET_GBK:{
                    try{
                        formBody.addEncoded("subject", URLEncoder.encode(subject,"GBK"))
                                .addEncoded("message",URLEncoder.encode(message,"GBK"));
                        break;
                    }
                    catch (Exception e){
                        e.printStackTrace();
                    }

                }
                case CHARSET_BIG5:{
                    try{
                        formBody.addEncoded("subject", URLEncoder.encode(subject,"BIG5"))
                                .addEncoded("message",URLEncoder.encode(message,"BIG5"));
                        break;
                    }
                    catch (Exception e){
                        e.printStackTrace();
                    }

                }

                default:{
                    formBody.add("subject",subject)
                            .add("message",message);
                }
            }

            if(selectPos >= 0 && selectPos < threadCategoryKeys.size()){
                String typeId = threadCategoryKeys.get(selectPos);
                formBody.add("typeid",typeId);
            }

            for (String aid : aids) {
                formBody.add("attachnew[" + aid + "]", "");
            }
            // add attachment
            List<UploadAttachment> uploadAttachmentList = postThreadViewModel.uploadAttachmentListLiveData.getValue();
            if(uploadAttachmentList !=null){
                for(UploadAttachment uploadAttachment : uploadAttachmentList){
                    switch (getCharsetType()){
                        case (CHARSET_GBK):{

                            try {
                                formBody.addEncoded(String.format(Locale.US,"attachnew[%d][description]",uploadAttachment.aid),
                                        URLEncoder.encode(uploadAttachment.description,"GBK"));
                                break;
                            } catch (UnsupportedEncodingException e) {
                                e.printStackTrace();
                            }

                        }
                        case (CHARSET_BIG5):{
                            try {
                                formBody.addEncoded(String.format(Locale.US,"attachnew[%d][description]",uploadAttachment.aid),
                                        URLEncoder.encode(uploadAttachment.description,"BIG5"));
                                break;
                            } catch (UnsupportedEncodingException e) {
                                e.printStackTrace();
                            }
                        }
                        default:{
                            formBody.add(String.format(Locale.US,"attachnew[%d][description]",uploadAttachment.aid),uploadAttachment.description);
                        }
                    }

                }
            }

            // if notify someone
            if(isAPostReply() && replyPost !=null){
                DateFormat df = DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.FULL, Locale.getDefault());
                String publishAtString = df.format(replyPost.publishAt);
                final int MAX_CHAR_LENGTH = 300;
                int trimEnd = Math.min(MAX_CHAR_LENGTH,replyPost.message.length());
                String replyMessage = replyPost.message.substring(0,trimEnd);
                String noticeTriMsg = getString(R.string.bbs_reply_notice_author_string,
                        URLUtils.getReplyPostURLInLabel(replyPost.pid, replyPost.tid),
                        replyPost.author,
                        publishAtString,
                        replyMessage

                );

                switch (getCharsetType()){
                    case (CHARSET_GBK):{
                        noticeTriMsg = EncodeStringByCharset(noticeTriMsg,"GBK");
                        break;
                    }
                    default:{

                    }
                }
                formBody.add("reppid", String.valueOf(replyPost.pid))
                        .add("reppost", String.valueOf(replyPost.pid))
                        .add("noticeauthormsg",replyPost.author)
                        .add("noticetrimstr",noticeTriMsg)
                ;
            }

            if (challenge != null) challenge.addTo(formBody, discuz.charset);
            if(needCaptcha()){
                SecureInfoResult secureInfoResult = postThreadViewModel.getSecureInfoResultMutableLiveData().getValue();
                if(secureInfoResult !=null){
                    formBody.add("seccodehash",secureInfoResult.secureVariables.secHash);

                            //.add("seccodeverify", binding.bbsPostCaptchaEditText.getText().toString());
                    String captcha=  binding.bbsPostCaptchaEditText.getText().toString();
                    switch (getCharsetType()){
                        case CHARSET_GBK:{
                            try {
                                formBody.addEncoded("seccodeverify", URLEncoder.encode(captcha,"GBK"))
                                ;
                                break;
                            } catch (UnsupportedEncodingException e) {
                                e.printStackTrace();
                            }
                        }
                        case CHARSET_BIG5:{
                            try {
                                formBody.addEncoded("seccodeverify", URLEncoder.encode(captcha,"BIG5"))
                                ;
                                break;
                            } catch (UnsupportedEncodingException e) {
                                e.printStackTrace();
                            }
                        }
                        default:{
                            formBody.add("seccodeverify", captcha);
                        }
                    }


                    if(isAPostReply()){
                        formBody.add("seccodemodid", "forum::viewthread");
                    }
                    else {
                        formBody.add("seccodemodid", "forum::post");
                    }
                }

            }






            FormBody form = formBody.build();
            Request.Builder builder = new Request.Builder().post(form);
            if(!isAPostReply()){
                builder.url(URLUtils.getPostThreadUrl(discuz, fid));
            }
            else {
                // int fidInt = Integer.parseInt(fid);
                int fidInt = Integer.parseInt(fid);
                builder.url(URLUtils.getReplyThreadUrl(discuz, fidInt,tid));

            }
            request = builder.build();
        }

        @Override
        protected String doInBackground(Void... voids) {
            if (poll != null) {
                try {
                    request = poll.attach(request);
                } catch (Exception e) {
                    pollFailed = true;
                    return null;
                }
            }
            if (voiceClip != null) {
                try {
                    request = VoiceNote.attach(request, client, URLUtils.getSWFUploadAttachmentUrl(discuz, fid),
                            user.uid, settings, voiceClip);
                } catch (Exception e) {
                    voiceFailed = true;
                    return null;
                }
            }
            try (Response response = client.newCall(request).execute()) {
                return response.isSuccessful() && response.body() != null ? response.body().string() : null;
            }
            catch (Exception e){
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(String s) {
            setEditing(true);
            submitting = false;
            super.onPostExecute(s);
            String message = s == null ? null : bbsParseUtils.parsePostThreadInfo(s);
            if(message == null){
                message = getString(pollFailed ? R.string.poll_unavailable : voiceFailed ? R.string.voice_failed : R.string.not_known);
            }


            boolean success = s != null && (isAPostReply() ? bbsParseUtils.isPostReplySuccessful(s) : bbsParseUtils.isPostThreadSuccessful(s));
            if (success) {
                binding.getRoot().removeCallbacks(pendingSave);
                boolean keep = !isAPostReply() && PreferenceManager.getDefaultSharedPreferences(getApplicationContext())
                        .getBoolean(getString(R.string.preference_key_send_post_backup), true);
                if (keep) saveDraft(false);
                else EditorDrafts.remove(PublishActivity.this, postThreadViewModel.bbsThreadDraftMutableLiveData.getValue());
                sent = true;
                Toasty.success(getApplicationContext(),message,Toast.LENGTH_LONG).show();
                finishAfterTransition();
            } else {
                saveDraft(false);
                Toasty.error(getApplicationContext(),message,Toast.LENGTH_SHORT).show();
            }
        }
    }

    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if(id == android.R.id.home){
            this.finishAfterTransition();
            return true;
        }
        else if(id == R.id.bbs_toolbar_send_item){
            if (submitting || sent) return true;
            if (Boolean.TRUE.equals(postThreadViewModel.isUploadingAttachmentLiveData.getValue())) {
                Toast.makeText(this, R.string.upload_wait, Toast.LENGTH_SHORT).show();
                return true;
            }
            readEditor();
            if(needCaptcha() && TextUtils.isEmpty(binding.bbsPostCaptchaEditText.getText())){
                Toasty.warning(getApplicationContext(),getString(R.string.captcha_required),Toast.LENGTH_SHORT).show();
                return true;
            }
            if(checkIfThreadCanBePosted()){
                // ensure whether user is agreed to publish
                if(!isAPostReply()){
                    PostThreadConfirmDialogFragment fragment = new PostThreadConfirmDialogFragment();
                    fragment.show(getSupportFragmentManager(),PostThreadConfirmDialogFragment.class.getSimpleName());
                }
                else {
                    submitOnce();
                }


            }
            else {
                // calling a prompt?
                Toasty.warning(this,getString(R.string.bbs_post_thread_subject_required),Toast.LENGTH_SHORT).show();

            }
            return true;
        }
        else if(id == R.id.bbs_post_thread_toolbar_save_draft){
            saveDraft(true);
            return true;
        }
        else {
            return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.bbs_post_thread_toolbar, menu);
        return true;
    }
}
