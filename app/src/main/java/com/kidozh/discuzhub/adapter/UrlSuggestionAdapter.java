package com.kidozh.discuzhub.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.RecyclerView;

import com.kidozh.discuzhub.R;
import com.kidozh.discuzhub.entities.SuggestURLInfo;
import com.kidozh.discuzhub.results.AddCheckResult;
import com.kidozh.discuzhub.utilities.bbsParseUtils;
import com.kidozh.discuzhub.utilities.NetworkUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class UrlSuggestionAdapter extends RecyclerView.Adapter<UrlSuggestionAdapter.IntroSuggestionViewHolder> {
    private final static String TAG = UrlSuggestionAdapter.class.getSimpleName();
    private List<SuggestURLInfo> suggestURLInfoList = new ArrayList<>();
    private Context context;

    private OnClickSuggestionListener mListener;

    public interface OnClickSuggestionListener{
        void onClickSuggestion(SuggestURLInfo suggestURLInfo);
        void onURLVerified(String base_url);
    }

    public void setSuggestURLInfoList(@NonNull List<SuggestURLInfo> suggestURLInfoList) {
        int oldSize = this.suggestURLInfoList.size();
        this.suggestURLInfoList.clear();
        notifyItemRangeRemoved(0,oldSize);
        this.suggestURLInfoList.addAll(suggestURLInfoList);
        notifyItemRangeInserted(0,suggestURLInfoList.size());
    }

    @NonNull
    @Override
    public IntroSuggestionViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        context = parent.getContext();
        // bind listener
        if(context instanceof OnClickSuggestionListener){
            mListener = (OnClickSuggestionListener) context;
        }
        else {
            throw new RuntimeException(context.toString()
                    + " must implement OnClickSuggestionListener");
        }

        return new IntroSuggestionViewHolder(LayoutInflater.from(context).inflate(R.layout.item_intro_url_suggestion,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull IntroSuggestionViewHolder holder, int position) {
        SuggestURLInfo suggestURLInfo = suggestURLInfoList.get(position);
        if (holder.request != null) holder.request.cancel();
        holder.request = null;
        holder.urlTextview.setText(suggestURLInfo.url);
        holder.descriptionTextview.setText(suggestURLInfo.name);
        holder.urlSuggestionCardview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mListener.onClickSuggestion(suggestURLInfo);
            }
        });
        if(!suggestURLInfo.valid){
            holder.checkProgressbar.setVisibility(View.VISIBLE);
            holder.suggestionOKIcon.setVisibility(View.GONE);
            queryBBSInfo(suggestURLInfo.url, holder);
        }
        else {
            holder.checkProgressbar.setVisibility(View.GONE);
            holder.suggestionOKIcon.setVisibility(View.VISIBLE);
            holder.suggestionOKIcon.setImageDrawable(context.getDrawable(R.drawable.ic_suggestion_check_ok_circle_24px));
        }


    }

    @Override
    public int getItemCount() {
        if(suggestURLInfoList == null){
            return 0;
        }
        else {
            return suggestURLInfoList.size();
        }

    }

    private void queryBBSInfo(String base_url, IntroSuggestionViewHolder holder){
        holder.checkProgressbar.setVisibility(View.VISIBLE);
        holder.suggestionOKIcon.setVisibility(View.GONE);
        String query_url = base_url + "/api/mobile/index.php?version=4&module=check";
        // judge the url
        OkHttpClient client = NetworkUtils.getPreferredClient(context);
        Request request;
        try{
            request = new Request.Builder().url(query_url).build();

        }
        catch (Exception e){
            holder.checkProgressbar.setVisibility(View.GONE);
            holder.suggestionOKIcon.setVisibility(View.VISIBLE);
            holder.suggestionOKIcon.setImageDrawable(context.getDrawable(R.drawable.ic_suggestion_check_error_outline_24px));
            return ;
        }
        holder.request = client.newCall(request);
        holder.request.enqueue(new Callback() {
            private void update(Call call, boolean valid) {
                holder.checkProgressbar.post(() -> {
                    if (call != holder.request || call.isCanceled() || holder.getBindingAdapterPosition() == RecyclerView.NO_POSITION) return;
                    holder.checkProgressbar.setVisibility(View.GONE);
                    holder.suggestionOKIcon.setVisibility(View.VISIBLE);
                    holder.suggestionOKIcon.setImageResource(valid ? R.drawable.ic_suggestion_check_circle_outline_24px
                            : R.drawable.ic_suggestion_check_error_outline_24px);
                    if (valid && mListener != null) mListener.onURLVerified(base_url);
                });
            }

            @Override public void onFailure(Call call, IOException error) { update(call, false); }

            @Override public void onResponse(Call call, Response response) {
                try (Response result = response) {
                    AddCheckResult check = result.isSuccessful() && result.body() != null
                            ? bbsParseUtils.parseCheckInfoResult(result.body().string()) : null;
                    update(call, check != null && !check.getSiteName().isEmpty());
                } catch (IOException | RuntimeException error) {
                    update(call, false);
                }
            }
        });
    }

    @Override public void onViewRecycled(@NonNull IntroSuggestionViewHolder holder) {
        if (holder.request != null) holder.request.cancel();
        holder.request = null;
        super.onViewRecycled(holder);
    }

    public static class IntroSuggestionViewHolder extends RecyclerView.ViewHolder{
        
        Call request;
        CardView urlSuggestionCardview;
        TextView urlTextview;
        TextView descriptionTextview;
        ProgressBar checkProgressbar;
        ImageView suggestionOKIcon;

        public IntroSuggestionViewHolder(@NonNull View itemView) {
            super(itemView);
            urlSuggestionCardview = itemView.findViewById(R.id.item_intro_url_suggestion_cardview);
            urlTextview = itemView.findViewById(R.id.item_intro_url_suggestion_url_textview);
            descriptionTextview = itemView.findViewById(R.id.item_intro_url_suggestion_description);
            checkProgressbar = itemView.findViewById(R.id.item_intro_url_suggestion_progressBar);
            suggestionOKIcon = itemView.findViewById(R.id.item_intro_url_suggestion_ok_icon);
        }
    }
}
