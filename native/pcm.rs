// One call per complete block. State persists across buffers and is owned by one utterance.
fn convert(input: &[u8], output: &mut [u8], rate: i32, format: i32, channels: usize, state: &mut [i32]) -> Option<usize> {
    let width = match format { 2 => 2, 3 => 1, 4 => 4, _ => return None };
    if !(1000..=384000).contains(&rate) || !(1..=8).contains(&channels) ||
        input.len() % (channels * width) != 0 || !(0..rate).contains(&state[0]) { return None; }
    let mut used = 0;
    let mut phase = state[0];
    let mut previous = state[1];
    for frame in input.chunks_exact(width * channels) {
        let mut sum = 0;
        for ch in frame.chunks_exact(width) {
            sum += match format {
                2 => i16::from_le_bytes([ch[0], ch[1]]) as i32,
                3 => (ch[0] as i32 - 128) * 256,
                _ => (f32::from_le_bytes([ch[0], ch[1], ch[2], ch[3]]).clamp(-1.0, 1.0) * 32767.0).round() as i32,
            };
        }
        let sample = sum / channels as i32;
        if previous == -65536 { previous = sample; }
        phase += 24000;
        while phase >= rate {
            phase -= rate;
            let value = sample - (sample - previous) * phase / 24000;
            output.get_mut(used..used + 2)?.copy_from_slice(&(value as i16).to_le_bytes());
            used += 2;
        }
        previous = sample;
    }
    state[0] = phase;
    state[1] = previous;
    Some(used)
}

// The JNI shim validates Java arrays and keeps their pointers live for this call.
#[no_mangle]
pub unsafe extern "C" fn fm_pcm(input: *const u8, len: usize, output: *mut u8, cap: usize,
                                rate: i32, format: i32, channels: i32, state: *mut i32) -> i32 {
    convert(std::slice::from_raw_parts(input, len), std::slice::from_raw_parts_mut(output, cap),
            rate, format, channels as usize, std::slice::from_raw_parts_mut(state, 2))
        .map_or(-1, |n| n as i32)
}

#[test]
fn stereo_downmix_and_upsample() {
    let mut out = [0u8; 8];
    assert_eq!(convert(&[0,0,4,0,4,0,8,0], &mut out, 12000, 2, 2, &mut [0,-65536]), Some(8));
    assert_eq!(out, [2,0,2,0,4,0,6,0]);
}
