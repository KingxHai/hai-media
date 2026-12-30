using Jellyfin.Plugin.HaiMedia.Injection;
using Jellyfin.Plugin.HaiMedia.Seerr;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Plugins;
using Microsoft.Extensions.DependencyInjection;

namespace Jellyfin.Plugin.HaiMedia;

public class PluginServiceRegistrator : IPluginServiceRegistrator
{
    public void RegisterServices(IServiceCollection serviceCollection, IServerApplicationHost applicationHost)
    {
        serviceCollection.AddHttpClient(SeerrClient.HttpClientName, c =>
        {
            c.Timeout = TimeSpan.FromSeconds(20);
            c.DefaultRequestHeaders.UserAgent.ParseAdd("HaiMedia-Jellyfin-Plugin");
        });
        serviceCollection.AddSingleton<SeerrClient>();
        serviceCollection.AddSingleton<Arr.SonarrClient>();
        serviceCollection.AddSingleton<Done.DoneStore>();
        serviceCollection.AddSingleton<Announce.AnnounceStore>();
        Audio.OriginalAudioProxy.Register(serviceCollection);
        serviceCollection.AddHostedService<InjectionService>();
        // Request-time injection: works without File Transformation (and never injects twice when both run)
        serviceCollection.AddTransient<Microsoft.AspNetCore.Hosting.IStartupFilter, IndexInjectionStartupFilter>();
    }
}
