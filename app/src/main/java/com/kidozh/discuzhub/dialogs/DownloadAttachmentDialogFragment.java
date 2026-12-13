package com.kidozh.discuzhub.dialogs;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kidozh.discuzhub.R;
import com.kidozh.discuzhub.hub.AttachmentFilesKt;
import com.kidozh.discuzhub.activities.BaseStatusActivity;
import com.kidozh.discuzhub.databinding.DialogAttachmentInformationBinding;
import com.kidozh.discuzhub.entities.Post;
import com.kidozh.discuzhub.utilities.TimeDisplayUtils;


public class DownloadAttachmentDialogFragment extends DialogFragment {
    private static String TAG = DownloadAttachmentDialogFragment.class.getSimpleName();
    @NonNull
    Post.Attachment attachment;


    DialogAttachmentInformationBinding binding;


    public static DownloadAttachmentDialogFragment create(Post.Attachment attachment) {
        Bundle args = new Bundle();
        args.putSerializable("file", attachment);
        DownloadAttachmentDialogFragment instance = new DownloadAttachmentDialogFragment();
        instance.setArguments(args);
        return instance;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        //return super.onCreateDialog(savedInstanceState);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireActivity());
        // Get the layout inflater
        LayoutInflater inflater = requireActivity().getLayoutInflater();

        // Inflate and set the layout for the dialog
        // Pass null as the parent view because its going in the dialog layout
        binding = DialogAttachmentInformationBinding.inflate(inflater);
        View view = binding.getRoot();
        attachment = (Post.Attachment) requireArguments().getSerializable("file");
        renderDialog();
        builder.setView(view).setTitle(R.string.download_file).setNegativeButton(android.R.string.cancel, null);
        if (attachment.price <= 0 || attachment.payed) {
            builder.setPositiveButton(android.R.string.ok, (dialog, which) ->
                    AttachmentFilesKt.queueAttachment((BaseStatusActivity) requireActivity(), attachment));
        } else {
            boolean zh = "zh".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
            builder.setMessage(zh ? "请先在论坛购买此附件" : "Purchase this attachment on the forum first");
        }
        return builder.create();
    }

    private void renderDialog(){
        binding.filename.setText(attachment.filename);
        binding.fileSize.setText(attachment.attachSize);
        if (attachment.updateAt != null) binding.fileUploadTime.setText(TimeDisplayUtils.getLocalePastTimeString(getContext(),attachment.updateAt));
        binding.fileDownloadTimes.setText(getString(R.string.attachment_download_time,attachment.downloads));
        if(attachment.price != 0){
            binding.filePriceTag.setVisibility(View.VISIBLE);
            binding.filePrice.setVisibility(View.VISIBLE);
            if(attachment.payed){
                binding.filePrice.setText(R.string.file_payed);
                binding.filePrice.setTextColor(getContext().getColor(R.color.colorSafeStatus));
            }
            else {
                binding.filePrice.setText(String.valueOf(attachment.price));
                binding.filePrice.setTextColor(getContext().getColor(R.color.MaterialColorDeepOrange));
            }

        }
        else {
            binding.filePriceTag.setVisibility(View.GONE);
            binding.filePrice.setVisibility(View.GONE);
        }
        if(attachment.remote){
            binding.remoteWarn.setVisibility(View.VISIBLE);
        }
        else {
            binding.remoteWarn.setVisibility(View.GONE);
        }
    }

}
