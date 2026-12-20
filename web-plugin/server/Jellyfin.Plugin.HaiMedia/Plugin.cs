using Jellyfin.Plugin.HaiMedia.Configuration;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Model.Plugins;
using MediaBrowser.Model.Serialization;

namespace Jellyfin.Plugin.HaiMedia;

/// <summary>Hai Media for Web: makes the Jellyfin web page feel like the Hai Media app.</summary>
public class Plugin : BasePlugin<PluginConfiguration>, IHasWebPages
{
    public static readonly Guid PluginId = Guid.Parse("cc8db610-3d4b-4d6b-9eec-bf08346d05b5");

    public Plugin(IApplicationPaths applicationPaths, IXmlSerializer xmlSerializer)
        : base(applicationPaths, xmlSerializer)
    {
        Instance = this;
    }

    public static Plugin? Instance { get; private set; }

    public override string Name => "Hai Media";

    public override Guid Id => PluginId;

    public override string Description => "Hai Media for Web: requests, home rows, logbook and per-series track languages in the Jellyfin web page.";

    /// <summary>Version string used for cache busting of the injected files.</summary>
    public static string AssetVersion => WebAssets.Version;

    public IEnumerable<PluginPageInfo> GetPages()
    {
        yield return new PluginPageInfo
        {
            Name = "HaiMedia",
            DisplayName = "Hai Media",
            EmbeddedResourcePath = "HaiMedia.configPage.html",
        };
    }
}
