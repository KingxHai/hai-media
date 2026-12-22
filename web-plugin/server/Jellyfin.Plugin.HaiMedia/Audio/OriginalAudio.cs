using System.Globalization;
using MediaBrowser.Model.Entities;

namespace Jellyfin.Plugin.HaiMedia.Audio;

/// <summary>
/// Pure rules for "start in the original language" (unit-tested): the title's original language, else the track marked
/// as original, else English, else leave Jellyfin's own choice.
/// </summary>
public static class OriginalAudio
{
    /// <summary>Jellyfin's value of AudioLanguagePreference for "Original language".</summary>
    public const string OriginalPreference = "OriginalLanguage";

    // ISO 639-2/B → 639-2/T, plus codes TMDB uses that aren't ISO 639-1
    private static readonly Dictionary<string, string> Aliases = new(StringComparer.Ordinal)
    {
        ["alb"] = "sqi", ["arm"] = "hye", ["baq"] = "eus", ["bur"] = "mya", ["chi"] = "zho", ["cze"] = "ces", ["dut"] = "nld",
        ["fre"] = "fra", ["geo"] = "kat", ["ger"] = "deu", ["gre"] = "ell", ["ice"] = "isl", ["mac"] = "mkd", ["mao"] = "mri",
        ["may"] = "msa", ["per"] = "fas", ["rum"] = "ron", ["slo"] = "slk", ["tib"] = "bod", ["wel"] = "cym",
        ["cn"] = "zho", ["yue"] = "zho", ["cmn"] = "zho", ["nob"] = "nor", ["nno"] = "nor", ["nb"] = "nor", ["nn"] = "nor",
    };

    /// <summary>A user who picked a fixed language keeps it; nothing or "Original language" follows these rules.</summary>
    public static bool AppliesTo(string? audioLanguagePreference)
        => string.IsNullOrWhiteSpace(audioLanguagePreference)
           || string.Equals(audioLanguagePreference, OriginalPreference, StringComparison.OrdinalIgnoreCase);

    /// <summary>Three-letter code ("en", "eng", "en-US" → "eng"); null when unknown.</summary>
    public static string? Normalise(string? language)
    {
        var l = language?.Trim().ToLowerInvariant().Split('-', '_')[0];
        if (string.IsNullOrEmpty(l) || l is "und" or "xx" or "zxx" or "mul" or "mis") return null;
        if (Aliases.TryGetValue(l, out var alias)) return alias;
        if (l.Length != 2) return l;
        try
        {
            var three = CultureInfo.GetCultureInfo(l).ThreeLetterISOLanguageName;
            return string.IsNullOrEmpty(three) || three == "ivl" ? l : three;
        }
        catch (CultureNotFoundException)
        {
            return l;
        }
    }

    /// <summary>Stream index to start with; null = keep Jellyfin's choice.</summary>
    public static int? Pick(IReadOnlyList<MediaStream>? streams, string? originalLanguage)
    {
        var audio = streams?.Where(s => s.Type == MediaStreamType.Audio).ToList();
        if (audio is null || audio.Count < 2) return null;

        var original = Normalise(originalLanguage);
        if (original is not null && Best(audio.Where(s => Normalise(s.Language) == original)) is { } match) return match.Index;

        // The flag only decides when it can't contradict the title's language.
        if (Best(audio.Where(s => s.IsOriginal && (original is null || Normalise(s.Language) is null))) is { } flagged) return flagged.Index;

        return Best(audio.Where(s => Normalise(s.Language) == "eng"))?.Index;
    }

    private static MediaStream? Best(IEnumerable<MediaStream> streams) => streams
        .OrderBy(IsExtra)
        .ThenByDescending(s => s.IsOriginal)
        .ThenByDescending(s => s.IsDefault)
        .ThenByDescending(s => s.Channels ?? 0)
        .ThenBy(s => s.Index)
        .FirstOrDefault();

    /// <summary>Commentary and audio description: only when there is nothing else in that language.</summary>
    private static bool IsExtra(MediaStream s)
    {
        var t = s.Title ?? string.Empty;
        return s.IsHearingImpaired
            || t.Contains("comment", StringComparison.OrdinalIgnoreCase)
            || t.Contains("descri", StringComparison.OrdinalIgnoreCase);
    }
}
