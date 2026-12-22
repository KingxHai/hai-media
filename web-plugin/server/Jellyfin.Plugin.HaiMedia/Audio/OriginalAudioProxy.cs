using System.Reflection;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Dto;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.MediaInfo;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HaiMedia.Audio;

/// <summary>
/// Wraps Jellyfin's IMediaSourceManager: after the server chose its default tracks for a user, this swaps in the original
/// language. Item pages, playback and conversion all go through here, so it works for every client. A DispatchProxy instead of
/// a hand-written wrapper: new interface members in a later Jellyfin can't stop the server from starting.
/// Off (the default) = every call goes straight through.
/// </summary>
public class OriginalAudioProxy : DispatchProxy
{
    private IMediaSourceManager _inner = null!;
    private ILogger? _log;

    /// <summary>Replaces the registration; leaves everything as it was when the server registers it in an unexpected way.</summary>
    public static void Register(IServiceCollection services)
    {
        var current = services.LastOrDefault(d => d.ServiceType == typeof(IMediaSourceManager));
        if (current?.ImplementationType is not { } type || current.Lifetime != ServiceLifetime.Singleton) return;
        services.AddSingleton(type);
        services.Remove(current);
        services.AddSingleton<IMediaSourceManager>(sp =>
        {
            var inner = (IMediaSourceManager)sp.GetRequiredService(type);
            var log = sp.GetService<ILoggerFactory>()?.CreateLogger("HaiMedia.OriginalAudio");
            try
            {
                return Wrap(inner, log);
            }
            catch (Exception e)
            {
                log?.LogError(e, "Original language audio is not available on this server");
                return inner;
            }
        });
    }

    internal static IMediaSourceManager Wrap(IMediaSourceManager inner, ILogger? log)
    {
        var proxy = Create<IMediaSourceManager, OriginalAudioProxy>();
        var self = (OriginalAudioProxy)(object)proxy;
        self._inner = inner;
        self._log = log;
        return proxy;
    }

    /// <summary>Test hook; the plugin setting in production.</summary>
    internal Func<bool> Enabled { get; set; } = () => Plugin.Instance?.Configuration.EnableOriginalAudio == true;

    protected override object? Invoke(MethodInfo? targetMethod, object?[]? args)
    {
        var result = targetMethod!.Invoke(_inner, BindingFlags.DoNotWrapExceptions, null, args, null);
        if (!Enabled() || args is null) return result;
        switch (targetMethod.Name)
        {
            case nameof(IMediaSourceManager.GetStaticMediaSources) when result is IReadOnlyList<MediaSourceInfo> list:
                Apply(list, args);
                return result;
            case nameof(IMediaSourceManager.GetPlaybackMediaSources) when result is Task<IReadOnlyList<MediaSourceInfo>> task:
                return ApplyAsync(task, args);
            default:
                return result;
        }
    }

    private async Task<IReadOnlyList<MediaSourceInfo>> ApplyAsync(Task<IReadOnlyList<MediaSourceInfo>> task, object?[] args)
    {
        var list = await task.ConfigureAwait(false);
        Apply(list, args);
        return list;
    }

    private void Apply(IReadOnlyList<MediaSourceInfo> sources, object?[] args)
    {
        // Never let this break playback: on any error Jellyfin's own choice stays.
        try
        {
            var user = args.OfType<User>().FirstOrDefault();
            if (user is null || args.OfType<BaseItem>().FirstOrDefault() is not Video item) return;
            if (!OriginalAudio.AppliesTo(user.AudioLanguagePreference)) return;
            var language = item.GetInheritedOriginalLanguage();
            foreach (var source in sources) ApplyTo(item, source, user, language);
        }
        catch (Exception e)
        {
            _log?.LogWarning(e, "Choosing the original language failed; keeping Jellyfin's choice");
        }
    }

    private void ApplyTo(BaseItem item, MediaSourceInfo source, User user, string? language)
    {
        // The viewer's own earlier choice for this title wins.
        if (source.DefaultAudioIndexSource.HasFlag(AudioIndexSource.User)) return;
        if (OriginalAudio.Pick(source.MediaStreams, language) is not { } index || index == source.DefaultAudioStreamIndex) return;

        // Subtitles depend on the audio language ("only when I don't understand it"): let Jellyfin decide again as if this were the only track.
        var only = new MediaSourceInfo
        {
            Id = source.Id,
            MediaStreams = source.MediaStreams.Where(s => s.Type != MediaStreamType.Audio || s.Index == index).ToList(),
        };
        _inner.SetDefaultAudioAndSubtitleStreamIndices(item, only, user);
        source.DefaultAudioStreamIndex = index;
        source.DefaultAudioIndexSource = AudioIndexSource.Language;
        source.DefaultSubtitleStreamIndex = only.DefaultSubtitleStreamIndex;
    }
}
