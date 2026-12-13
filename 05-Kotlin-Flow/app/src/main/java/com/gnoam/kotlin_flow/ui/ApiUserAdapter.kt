package com.gnoam.kotlin_flow.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.gnoam.kotlin_flow.api.ApiUser
import com.gnoam.kotlin_flow.databinding.ItemLayoutBinding

/** ListAdapter: submitList 로 새 목록을 주면 DiffUtil 이 바뀐 항목만 갱신한다(notifyDataSetChanged 불필요). */
class ApiUserAdapter : ListAdapter<ApiUser, ApiUserAdapter.ViewHolder>(Diff) {

    class ViewHolder(private val binding: ItemLayoutBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(user: ApiUser) {
            binding.textViewUserName.text = user.name
            binding.textViewUserEmail.text = user.email
            Glide.with(binding.imageViewAvatar).load(user.avatar).into(binding.imageViewAvatar)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemLayoutBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    private object Diff : DiffUtil.ItemCallback<ApiUser>() {
        override fun areItemsTheSame(old: ApiUser, new: ApiUser) = old.id == new.id && old.name == new.name
        override fun areContentsTheSame(old: ApiUser, new: ApiUser) = old == new
    }
}
