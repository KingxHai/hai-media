using System.Text.Json;
using Jellyfin.Plugin.HaiMedia.Injection;
using Jellyfin.Plugin.HaiMedia.Seerr;

namespace Jellyfin.Plugin.HaiMedia.Tests;

public class SeerrPathPolicyTests
{
    [Theory]
    [InlineData("GET", "search", "search")]
    [InlineData("GET", "/search/", "search")]
    [InlineData("GET", "discover/movies", "discover/movies")]
    [InlineData("GET", "discover/genreslider/tv", "discover/genreslider/tv")]
    [InlineData("GET", "movie/603", "movie/603")]
    [InlineData("GET", "movie/603/recommendations", "movie/603/recommendations")]
    [InlineData("GET", "tv/1399/season/1", "tv/1399/season/1")]
    [InlineData("GET", "collection/10", "collection/10")]
    [InlineData("GET", "genres/movie", "genres/movie")]
    [InlineData("GET", "request", "request")]
    [InlineData("GET", "request/count", "request/count")]
    [InlineData("GET", "auth/me", "auth/me")]
    [InlineData("GET", "settings/public", "settings/public")]
    [InlineData("POST", "request", "request")]
    [InlineData("post", "request", "request")]
    [InlineData("POST", "request/12/approve", "request/12/approve")]
    [InlineData("POST", "request/12/decline", "request/12/decline")]
    [InlineData("POST", "request/12/retry", "request/12/retry")]
    [InlineData("POST", "issue", "issue")]
    [InlineData("DELETE", "media/42", "media/42")]
    [InlineData("DELETE", "media/42/file", "media/42/file")]
    public void Allowed(string method, string path, string expected)
        => Assert.Equal(expected, SeerrPathPolicy.Check(method, path));

    [Theory]
    [InlineData("GET", "")]
    [InlineData("GET", null)]
    [InlineData("GET", "user")]
    [InlineData("GET", "user/1")]
    [InlineData("GET", "settings/main")]
    [InlineData("GET", "settings/public/x")]
    [InlineData("GET", "discover")] // prefix needs a sub path
    [InlineData("GET", "movie")]
    [InlineData("GET", "request/1")]
    [InlineData("GET", "auth/logout")]
    [InlineData("GET", "movie/../user")]
    [InlineData("GET", "movie/%2e%2e/user")]
    [InlineData("GET", "movie//603")]
    [InlineData("GET", "movie\\603")]
    [InlineData("GET", "movie/603?x=1")]
    [InlineData("POST", "search")]
    [InlineData("GET", "request/1/approve")]
    [InlineData("POST", "request/abc/approve")]
    [InlineData("POST", "request/1/delete")]
    [InlineData("POST", "request/1/pending")]
    [InlineData("POST", "request/1234567890/approve")]
    [InlineData("POST", "request/count")]
    [InlineData("POST", "movie/603")]
    [InlineData("DELETE", "request")]
    [InlineData("DELETE", "media/abc")]
    [InlineData("DELETE", "media/42/other")]
    [InlineData("GET", "media/42/file")]
    [InlineData("PUT", "request")]
    [InlineData("GET", "discover/a/b/c/d/e/f")]
    public void Rejected(string method, string? path)
        => Assert.Null(SeerrPathPolicy.Check(method, path));

    [Theory]
    [InlineData("POST", "request/12/approve", true)]
    [InlineData("POST", "request/12/decline", true)]
    [InlineData("POST", "request/12/retry", true)]
    [InlineData("DELETE", "media/42", true)]
    [InlineData("DELETE", "media/42/file", true)]
    [InlineData("POST", "request", false)] // anyone may request
    [InlineData("POST", "issue", false)]   // anyone may report a problem
    [InlineData("GET", "request", false)]
    public void AdminOnly(string method, string path, bool expected)
        => Assert.Equal(expected, SeerrPathPolicy.IsAdminOnly(method, path));
}

public class SeerrUserMapTests
{
    private const string Page = """
    {
      "pageInfo": { "pages": 1, "results": 4 },
      "results": [
        { "id": 1, "jellyfinUserId": "0F5E2A9C1B2D4E6F8A9B0C1D2E3F4A5B", "displayName": "owner" },
        { "id": 7, "jellyfinUserId": "aa11bb22-cc33-dd44-ee55-ff6677889900" },
        { "id": 9, "plexId": 1234 },
        { "id": 12, "jellyfinUserId": null }
      ]
    }
    """;

    private static Dictionary<string, int> Map()
    {
        var map = new Dictionary<string, int>();
        using var doc = JsonDocument.Parse(Page);
        Assert.Equal(4, SeerrUserMap.AddPage(doc.RootElement, map));
        return map;
    }

    [Fact]
    public void MatchesRegardlessOfDashesAndCase()
    {
        var map = Map();
        Assert.Equal(1, SeerrUserMap.Find(map, "0f5e2a9c-1b2d-4e6f-8a9b-0c1d2e3f4a5b"));
        Assert.Equal(7, SeerrUserMap.Find(map, "AA11BB22CC33DD44EE55FF6677889900"));
    }

    [Fact]
    public void UnknownUserIsNull()
    {
        Assert.Null(SeerrUserMap.Find(Map(), "ffffffffffffffffffffffffffffffff"));
        Assert.Equal(2, Map().Count); // users without a Jellyfin id are skipped
    }

    [Fact]
    public void GarbagePageIsEmpty()
    {
        var map = new Dictionary<string, int>();
        using var doc = JsonDocument.Parse("""{ "message": "Unauthorized" }""");
        Assert.Equal(0, SeerrUserMap.AddPage(doc.RootElement, map));
        Assert.Empty(map);
    }

    [Theory]
    [InlineData("https://req.example.com", "https://req.example.com/api/v1/")]
    [InlineData("https://req.example.com/", "https://req.example.com/api/v1/")]
    [InlineData("https://req.example.com/api/v1", "https://req.example.com/api/v1/")]
    [InlineData(" http://10.0.0.2:5055/seerr/ ", "http://10.0.0.2:5055/seerr/api/v1/")]
    public void ApiBase(string url, string expected) => Assert.Equal(expected, SeerrClient.ApiBase(url));
}

public class IndexTransformerTests
{
    [Fact]
    public void InjectsOnceBeforeHead()
    {
        var html = "<html><head><title>Jellyfin</title></head><body></body></html>";
        var once = IndexTransformer.Inject(html, "1.2.3-abc");
        Assert.Contains("../HaiMedia/web/hm-core.js?v=1.2.3-abc", once, StringComparison.Ordinal);
        Assert.True(once.IndexOf("hm-core.js", StringComparison.Ordinal) < once.IndexOf("</head>", StringComparison.Ordinal));
        Assert.Equal(once, IndexTransformer.Inject(once, "1.2.3-abc"));
    }
}
