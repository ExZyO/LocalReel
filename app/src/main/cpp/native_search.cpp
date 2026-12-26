#include <jni.h>
#include <cstdint>
#include <cstring>
#include <vector>

#if defined(__linux__) || defined(__ANDROID__)
#include <sys/mman.h>
#endif

#if defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace {

inline uint8_t fold_ascii_lower(uint8_t b) {
    return (b >= 'A' && b <= 'Z') ? static_cast<uint8_t>(b + 32) : b;
}

inline int32_t count_utf16_chars(const uint8_t* data, int32_t from, int32_t to) {
    int32_t chars = 0;
    int32_t i = from;
#if defined(__aarch64__)
    const uint8x16_t mask_cont = vdupq_n_u8(0xC0u);
    const uint8x16_t val_cont = vdupq_n_u8(0x80u);
    const uint8x16_t mask_4b = vdupq_n_u8(0xF8u);
    const uint8x16_t val_4b = vdupq_n_u8(0xF0u);
    const uint8x16_t ones = vdupq_n_u8(1u);
    while (i + 16 <= to) {
        uint8x16_t v = vld1q_u8(data + i);
        uint8x16_t is_cont = vceqq_u8(vandq_u8(v, mask_cont), val_cont);
        uint8x16_t is_lead = vmvnq_u8(is_cont);
        uint8x16_t is_4b = vceqq_u8(vandq_u8(v, mask_4b), val_4b);
        uint8x16_t contrib = vaddq_u8(vandq_u8(is_lead, ones), vandq_u8(is_4b, ones));
        chars += static_cast<int32_t>(vaddvq_u8(contrib));
        i += 16;
    }
#endif
    while (i < to) {
        uint8_t b = data[i];
        if ((b & 0xC0u) != 0x80u) {
            chars++;
            if ((b & 0xF8u) == 0xF0u) chars++;
        }
        i++;
    }
    return chars;
}

inline bool verify_middle(
    const uint8_t* data,
    int32_t pos,
    const uint8_t* needle,
    int32_t m,
    bool case_sensitive
) {
    if (case_sensitive) {
        return m <= 2 || std::memcmp(data + pos + 1, needle + 1, static_cast<size_t>(m - 2)) == 0;
    }
    for (int32_t k = 1; k < m - 1; ++k) {
        if (fold_ascii_lower(data[pos + k]) != needle[k]) return false;
    }
    return true;
}

// Finds the first byte offset of `needle` inside `data` (length `len`), or -1 if absent.
int32_t find_first_ascii(
    const uint8_t* data,
    int32_t len,
    const uint8_t* needle,
    int32_t m,
    bool case_sensitive
) {
    if (m <= 0 || len < m) return -1;
    int32_t i = 0;
    const int32_t limit = len - m;
    const uint8_t first = needle[0];
    const uint8_t last = needle[m - 1];

#if defined(__aarch64__)
    const uint8x16_t v_first = vdupq_n_u8(first);
    const uint8x16_t v_last = vdupq_n_u8(last);
    const uint8x16_t v_A = vdupq_n_u8('A');
    const uint8x16_t v_Z = vdupq_n_u8('Z');
    const uint8x16_t v_bit = vdupq_n_u8(0x20u);

    while (i + 16 <= limit + 1) {
        uint8x16_t head = vld1q_u8(data + i);
        uint8x16_t tail = vld1q_u8(data + i + m - 1);
        if (!case_sensitive) {
            uint8x16_t h_mask = vandq_u8(vcgeq_u8(head, v_A), vcleq_u8(head, v_Z));
            head = vorrq_u8(head, vandq_u8(h_mask, v_bit));
            uint8x16_t t_mask = vandq_u8(vcgeq_u8(tail, v_A), vcleq_u8(tail, v_Z));
            tail = vorrq_u8(tail, vandq_u8(t_mask, v_bit));
        }
        uint8x16_t eq = vandq_u8(vceqq_u8(head, v_first), vceqq_u8(tail, v_last));
        uint64_t lo = vgetq_lane_u64(vreinterpretq_u64_u8(eq), 0);
        uint64_t hi = vgetq_lane_u64(vreinterpretq_u64_u8(eq), 1);
        if ((lo | hi) == 0ULL) {
            i += 16;
            continue;
        }
        for (int lane = 0; lane < 2; ++lane) {
            uint64_t bits = (lane == 0) ? lo : hi;
            int32_t base = i + lane * 8;
            while (bits != 0ULL) {
                int tz = __builtin_ctzll(bits) >> 3;
                int32_t pos = base + tz;
                bits &= ~(0xFFULL << (tz * 8));
                if (pos > limit) break;
                if (verify_middle(data, pos, needle, m, case_sensitive)) {
                    return pos;
                }
            }
        }
        i += 16;
    }
#endif

    // Scalar Boyer-Moore-Horspool tail / non-ARM64 path
    int32_t skip[256];
    for (int k = 0; k < 256; ++k) skip[k] = m;
    for (int32_t k = 0; k < m - 1; ++k) {
        uint8_t nb = needle[k];
        skip[nb] = m - 1 - k;
        if (!case_sensitive && nb >= 'a' && nb <= 'z') {
            skip[nb - 32] = m - 1 - k;
        }
    }
    const int32_t last_idx = m - 1;
    while (i <= limit) {
        uint8_t tail_b = data[i + last_idx];
        uint8_t tail_f = case_sensitive ? tail_b : fold_ascii_lower(tail_b);
        if (tail_f == last) {
            uint8_t head_b = data[i];
            uint8_t head_f = case_sensitive ? head_b : fold_ascii_lower(head_b);
            if (head_f == first && verify_middle(data, i, needle, m, case_sensitive)) {
                return i;
            }
        }
        i += skip[tail_b];
    }
    return -1;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_localreel_app_feature_search_NativeMediaSearchBridge_scanEntriesMultiTokenAscii(
    JNIEnv* env,
    jobject /* thiz */,
    jobject mapped_buffer,
    jlongArray entry_offsets,
    jintArray entry_lengths,
    jintArray entry_indices,
    jbyteArray packed_tokens,
    jintArray token_offsets,
    jintArray token_lengths,
    jboolean case_sensitive,
    jint max_hits,
    jintArray out_packed_hits
) {
    if (!mapped_buffer || !entry_offsets || !entry_lengths || !entry_indices ||
        !packed_tokens || !token_offsets || !token_lengths || !out_packed_hits) {
        return -1L;
    }
    auto* raw_base = static_cast<const uint8_t*>(env->GetDirectBufferAddress(mapped_buffer));
    jlong buf_cap = env->GetDirectBufferCapacity(mapped_buffer);
    if (!raw_base || buf_cap <= 0) return -1L;

    jsize entry_count = env->GetArrayLength(entry_indices);
    jsize token_count = env->GetArrayLength(token_lengths);
    if (entry_count <= 0 || token_count <= 0) return 0L;
    if (env->GetArrayLength(entry_offsets) < entry_count ||
        env->GetArrayLength(entry_lengths) < entry_count ||
        env->GetArrayLength(token_offsets) < token_count) {
        return -1L;
    }

    jsize packed_len = env->GetArrayLength(packed_tokens);
    if (packed_len <= 0 || packed_len > 4096) return -1L;
    std::vector<uint8_t> tok_buf(static_cast<size_t>(packed_len));
    env->GetByteArrayRegion(packed_tokens, 0, packed_len, reinterpret_cast<jbyte*>(tok_buf.data()));

    std::vector<jint> t_off(static_cast<size_t>(token_count));
    std::vector<jint> t_len(static_cast<size_t>(token_count));
    env->GetIntArrayRegion(token_offsets, 0, token_count, t_off.data());
    env->GetIntArrayRegion(token_lengths, 0, token_count, t_len.data());
    for (jsize t = 0; t < token_count; ++t) {
        if (t_off[t] < 0 || t_len[t] <= 0 || t_off[t] + t_len[t] > packed_len) return -1L;
    }

    std::vector<jlong> offsets(static_cast<size_t>(entry_count));
    std::vector<jint> lengths(static_cast<size_t>(entry_count));
    std::vector<jint> indices(static_cast<size_t>(entry_count));
    env->GetLongArrayRegion(entry_offsets, 0, entry_count, offsets.data());
    env->GetIntArrayRegion(entry_lengths, 0, entry_count, lengths.data());
    env->GetIntArrayRegion(entry_indices, 0, entry_count, indices.data());

    int32_t max_store = max_hits < 0 ? 0 : static_cast<int32_t>(max_hits);
    int32_t cap_by_array = static_cast<int32_t>(env->GetArrayLength(out_packed_hits) / 3);
    if (max_store > cap_by_array) max_store = cap_by_array;

    std::vector<int32_t> packed;
    packed.reserve(static_cast<size_t>(max_store > 1024 ? 1024 : max_store) * 3);

    int64_t stored_count = 0;
    int64_t total_matches = 0;
    const bool cs = (case_sensitive == JNI_TRUE);

    const uint8_t* first_tok = tok_buf.data() + t_off[0];
    const int32_t first_len = static_cast<int32_t>(t_len[0]);

    for (jsize b = 0; b < entry_count; ++b) {
        int64_t off = static_cast<int64_t>(offsets[b]);
        int32_t len = static_cast<int32_t>(lengths[b]);
        if (off < 0 || len < 0 || off + len > buf_cap) return -1L;
        if (len < first_len) continue;

        const uint8_t* slice = raw_base + off;
        int32_t pos = find_first_ascii(slice, len, first_tok, first_len, cs);
        if (pos < 0) continue;

        bool all_matched = true;
        for (jsize t = 1; t < token_count; ++t) {
            const uint8_t* tok = tok_buf.data() + t_off[t];
            int32_t tl = static_cast<int32_t>(t_len[t]);
            if (find_first_ascii(slice, len, tok, tl, cs) < 0) {
                all_matched = false;
                break;
            }
        }
        if (!all_matched) continue;

        total_matches++;
        if (stored_count < max_store) {
            int32_t char_start = count_utf16_chars(slice, 0, pos);
            packed.push_back(static_cast<int32_t>(indices[b]));
            packed.push_back(char_start);
            packed.push_back(char_start + first_len);
            stored_count++;
        }
    }

    if (!packed.empty()) {
        env->SetIntArrayRegion(out_packed_hits, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return (static_cast<jlong>(stored_count & 0xFFFFFFFFLL) << 32) |
           static_cast<jlong>(total_matches & 0xFFFFFFFFLL);
}

extern "C" JNIEXPORT void JNICALL
Java_com_localreel_app_feature_search_NativeMediaSearchBridge_prefetchMappedBuffer(
    JNIEnv* env,
    jobject /* thiz */,
    jobject mapped_buffer
) {
#if defined(__linux__) || defined(__ANDROID__)
    if (!mapped_buffer) return;
    void* raw_base = env->GetDirectBufferAddress(mapped_buffer);
    jlong buf_cap = env->GetDirectBufferCapacity(mapped_buffer);
    if (!raw_base || buf_cap <= 0) return;
    madvise(raw_base, static_cast<size_t>(buf_cap), MADV_WILLNEED);
#else
    (void)env;
    (void)mapped_buffer;
#endif
}
