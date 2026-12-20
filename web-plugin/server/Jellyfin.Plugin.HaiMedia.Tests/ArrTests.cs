using System.Text.Json.Nodes;
using Jellyfin.Plugin.HaiMedia.Arr;

namespace Jellyfin.Plugin.HaiMedia.Tests;

public class ArrTests
{
    [Fact]
    public void UnmonitorSeasonOnlyTouchesThatSeason()
    {
        var series = JsonNode.Parse("""{"id":7,"title":"Show","seasons":[{"seasonNumber":1,"monitored":true},{"seasonNumber":2,"monitored":true}]}""")!.AsObject();
        Assert.True(SonarrLogic.UnmonitorSeason(series, 2));
        Assert.True(series["seasons"]![0]!["monitored"]!.GetValue<bool>());
        Assert.False(series["seasons"]![1]!["monitored"]!.GetValue<bool>());
        Assert.False(SonarrLogic.UnmonitorSeason(series, 5));
    }

    [Fact]
    public void EpisodeIdsOfSeason()
    {
        var eps = JsonNode.Parse("""[{"id":1,"seasonNumber":1},{"id":2,"seasonNumber":2},{"id":3,"seasonNumber":2}]""")!.AsArray();
        Assert.Equal(new List<int> { 2, 3 }, SonarrLogic.EpisodeIds(eps, 2));
    }

    [Theory]
    [InlineData("http://192.168.1.10:8989/", "http://192.168.1.10:8989")]
    [InlineData("https://sonarr.example.com/base/", "https://sonarr.example.com/base")]
    [InlineData("ftp://x", null)]
    [InlineData("", null)]
    public void BaseUrl(string url, string? expected) => Assert.Equal(expected, SonarrLogic.BaseUrl(url));
}
