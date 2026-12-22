using Jellyfin.Plugin.HaiMedia.Audio;
using MediaBrowser.Model.Entities;
using Xunit;

namespace Jellyfin.Plugin.HaiMedia.Tests;

public class OriginalAudioTests
{
    private static MediaStream A(int i, string? lang, bool def = false, bool orig = false, string? title = null, int ch = 6)
        => new() { Type = MediaStreamType.Audio, Index = i, Language = lang, IsDefault = def, IsOriginal = orig, Title = title, Channels = ch };

    private static readonly MediaStream[] Multi = [A(1, "fre", def: true), A(2, "eng")];

    [Theory]
    [InlineData("en", 2)]
    [InlineData("fr", 1)]
    [InlineData("ko", 2)] // not in the file → English
    [InlineData(null, 2)]
    [InlineData("xx", 2)]
    public void PicksTheOriginalLanguageOverTheDefaultTrack(string? original, int expected)
        => Assert.Equal(expected, OriginalAudio.Pick(Multi, original));

    [Fact]
    public void FlagDecidesWithoutMetadataButNeverAgainstIt()
    {
        MediaStream[] s = [A(1, "fra", def: true), A(2, "kor", orig: true), A(3, "eng")];
        Assert.Equal(2, OriginalAudio.Pick(s, null));
        Assert.Equal(3, OriginalAudio.Pick(s, "en"));
        Assert.Equal(3, OriginalAudio.Pick(s, "ja"));
    }

    [Fact]
    public void LeavesJellyfinsChoiceWhenNothingFits()
    {
        Assert.Null(OriginalAudio.Pick([A(1, "fra", def: true), A(2, "deu")], "ko"));
        Assert.Null(OriginalAudio.Pick([A(1, "fra")], "en"));
        Assert.Null(OriginalAudio.Pick(null, "en"));
    }

    [Fact]
    public void SkipsCommentaryAndAudioDescription()
        => Assert.Equal(4, OriginalAudio.Pick(
            [A(1, "fra", def: true), A(2, "eng", title: "Director's commentary"), A(3, "eng", title: "Audio description", ch: 8), A(4, "eng", ch: 2)], "en"));

    [Theory]
    [InlineData("en", "eng")]
    [InlineData("en-US", "eng")]
    [InlineData("dut", "nld")]
    [InlineData("nl", "nld")]
    [InlineData("ja", "jpn")]
    [InlineData("cn", "zho")]
    [InlineData("no", "nor")]
    [InlineData("und", null)]
    [InlineData("", null)]
    public void NormalisesCodes(string code, string? expected) => Assert.Equal(expected, OriginalAudio.Normalise(code));

    [Theory]
    [InlineData(null, true)]
    [InlineData("", true)]
    [InlineData("OriginalLanguage", true)]
    [InlineData("nld", false)]
    public void AFixedLanguageIsKept(string? preference, bool applies) => Assert.Equal(applies, OriginalAudio.AppliesTo(preference));
}
