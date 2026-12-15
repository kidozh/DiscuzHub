package com.kidozh.discuzhub.activities

import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.adapter.UrlSuggestionAdapter
import com.kidozh.discuzhub.adapter.UrlSuggestionAdapter.OnClickSuggestionListener
import com.kidozh.discuzhub.databinding.ActivityBbsAddIntroBinding
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.SuggestURLInfo
import com.kidozh.discuzhub.utilities.AnimationUtils.getAnimatedAdapter
import com.kidozh.discuzhub.utilities.AnimationUtils.getRecyclerviewAnimation
import com.kidozh.discuzhub.utilities.VibrateUtils
import com.kidozh.discuzhub.viewModels.AddBBSViewModel
import es.dmoral.toasty.Toasty
import com.kidozh.discuzhub.utilities.ForumAddress

class AddIntroActivity : BaseStatusActivity(), OnClickSuggestionListener {
    var adapter: UrlSuggestionAdapter = UrlSuggestionAdapter()
    lateinit var viewModel: AddBBSViewModel
    var binding: ActivityBbsAddIntroBinding? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBbsAddIntroBinding.inflate(layoutInflater)
        setContentView(binding!!.root)
        viewModel = ViewModelProvider(this)[AddBBSViewModel::class.java]
        configureRecyclerview()
        bindViewModel()
        configureUrlEditText()
        configureContinueBtn()
        configureAddGuide()
    }

    private fun configureAddGuide() {
        binding!!.bbsAddGuide.paintFlags = binding!!.bbsAddGuide.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding!!.bbsAddGuide.setOnClickListener {
            val uri = Uri.parse("https://discuzhub.kidozh.com/add-a-bbs-guide/")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        }
    }

    private fun configureRecyclerview() {

        binding!!.bbsAddIntroRecyclerview.layoutManager = LinearLayoutManager(this)
        binding!!.bbsAddIntroRecyclerview.setHasFixedSize(true)
        binding!!.bbsAddIntroRecyclerview.adapter = getAnimatedAdapter(this, adapter)
        binding!!.bbsAddIntroRecyclerview.itemAnimator = getRecyclerviewAnimation(this)
    }

    private fun bindViewModel() {
        viewModel.currentURLLiveData.observe(this) { s -> // need to analyze the URL
            hasSubmitAutoVerify = false
            val suggestURLInfos = getSuggestedURLList(s)
            adapter.setSuggestURLInfoList(suggestURLInfos)
        }
        viewModel.isLoadingLiveData.observe(this) { aBoolean ->
            if (aBoolean) {
                binding!!.bbsAddIntroProgressBar.visibility = View.VISIBLE
            } else {
                binding!!.bbsAddIntroProgressBar.visibility = View.GONE
            }
        }
        viewModel.errorTextLiveData.observe(this) { s ->
            if (s.isNotEmpty()) {
                Toasty.warning(application, s, Toast.LENGTH_SHORT).show()
            }
        }
        viewModel.verifiedBBS.observe(this, Observer { bbsInformation: Discuz? ->
            if (bbsInformation != null) {
                Toasty.success(this,
                        getString(R.string.add_a_bbs_successfully, bbsInformation.site_name),
                        Toast.LENGTH_SHORT).show()
                finishAfterTransition()
            }
        })
    }

    private fun getSuggestedURLList(urlString: String): List<SuggestURLInfo> {
        if (urlString.isBlank()) return listOf(
            SuggestURLInfo("https://www.dismall.com", getString(R.string.bbs_url_example_discuz_support), true),
            SuggestURLInfo("https://keylol.com", getString(R.string.bbs_url_example_keylol), true),
            SuggestURLInfo("https://bbs.qzzn.com", getString(R.string.bbs_url_example_qzzn), true)
        )
        val base = ForumAddress.base(urlString) ?: return emptyList()
        val host = base.substringAfter("://").substringBefore('/')
        if ('.' !in host && ':' !in host && host != "localhost") return emptyList()
        return listOf(SuggestURLInfo(base, getString(R.string.bbs_url_suggestion_host), false))
    }

    private fun configureUrlEditText() {
        binding!!.bbsAddIntroUrlEdittext.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                viewModel.updateInput(s.toString())
            }

            override fun afterTextChanged(s: Editable) {}
        })
    }

    private fun configureContinueBtn() {
        binding!!.bbsAddIntroContinueButton.setOnClickListener { viewModel.verifyURL() }
    }

    override fun onClickSuggestion(suggestURLInfo: SuggestURLInfo) {
        VibrateUtils.vibrateForClick(this)
        // lazy load
        if (binding!!.bbsAddIntroUrlEdittext.text.toString() != suggestURLInfo.url) {
            binding!!.bbsAddIntroUrlEdittext.setText(suggestURLInfo.url)
        }
    }

    var hasSubmitAutoVerify = false
    override fun onURLVerified(base_url: String) {
        if (!hasSubmitAutoVerify && binding!!.autoAddBbs.isChecked &&
            base_url == ForumAddress.base(viewModel.currentURLLiveData.value.orEmpty())) {
            hasSubmitAutoVerify = true
            viewModel.verifyURL()
        }
    }
}
