package com.sanayu.music.cinema

/** By what a row is put in order, where its place in it is worth telling. */
enum class Ranking {
    /** What is watched most now: views a day since it was put up, or in the last week. */
    Now,
    /** What was watched most of all. */
    Ever,
}

/** A row of titles on the Cinema page, in the order they stand there. */
enum class Shelf(
    val source: Source,
    /** Its titles have episodes. */
    val series: Boolean = false,
    /** In the Archive's own search language. */
    internal val query: String? = null,
    /** On YouTube, each kept by one of the [Channel]s. */
    internal val playlists: List<String> = emptyList(),
    /** What was put up last comes first. */
    internal val newest: Boolean = false,
    /** What Wikimedia's films of this kind are called there, for while the Archive can't be reached. */
    internal val genre: Regex? = null,
    /** The first is the most watched, by what the source itself counts. */
    val ranking: Ranking? = null,
) {
    MovieBoxTrending(Source.MovieBox),
    MovieBoxMovies(Source.MovieBox),
    MovieBoxSeries(Source.MovieBox, series = true),
    Trending(Source.YouTube, ranking = Ranking.Now),
    TrendingShows(Source.YouTubeSeries, series = true, ranking = Ranking.Now),
    NewSouth(Source.YouTube, playlists = listOf("PLM04gKlQ45gg", "PLvdrEOxqEIXw-BUJuBjv9PhTYpEJ-7bey", "PLZsbk0pNMByU", "PLaEL1LTyEXg1JWkyrmTZwwdKpS-Y40nAA"), newest = true),
    NewHindi(Source.YouTube, playlists = listOf("PLfT2x_rqm6fxG-LhmqOBO-spgN9zeH7Uw", "PLVeGq8yvmEoYQVl7F3wQ0zz0sBVZPQ1QT")),
    Shows(Source.YouTubeSeries, series = true),
    Bollywood(Source.YouTube, playlists = listOf("PLCpyHBV-HomE", "PLZZS4Hg-KKQhxcnpXZ9fpdvPX7uwrCz5Y")),
    Hollywood(Source.YouTube, playlists = listOf("PLYCGB2FR2jUqtU0BO8tkJ82X5XcB8yfcH", "PLYCGB2FR2jUpZewMIgBI48xhvhosT1O4t", "PLYCGB2FR2jUqqglZxAw-zVzu2CeRTZ_kv")),
    SouthHits(Source.YouTube, playlists = listOf("PLA4QLIZCyCDw", "PLHr3fwvvR1Dk", "PLfT2x_rqm6fxm0-qoPjMMImrZ_-hYazV5")),
    Action(Source.YouTube, playlists = listOf("PLMs0TARndXFA", "PLfT2x_rqm6fxWsu74giXphXVWpcgv8NAr")),
    Laughs(Source.YouTube, playlists = listOf("PLfT2x_rqm6fy20cXiAKwMiSuHhDUd_AL_", "PLYCGB2FR2jUoTPLYDjh-f3C7G37PYXUcI")),
    Romance(Source.YouTube, playlists = listOf("PLfT2x_rqm6fwb-YBASqTHU_Tv6c2niHUR")),
    Horror(Source.YouTube, playlists = listOf("PLfT2x_rqm6fycK97TcEpTjxJjNyytjbk-", "PLYCGB2FR2jUptGuh7VJGqj0cXsHRm29As")),
    Critics(Source.YouTube, playlists = listOf("PLfT2x_rqm6fy63_VvZmAEWA3_yFqtKoaF")),
    HindiClassics(Source.YouTube, playlists = listOf("PLfT2x_rqm6fwchP9Gqhq1sbYVPeGV2CQ3")),
    MostWatched(Source.YouTube, ranking = Ranking.Ever),
    IndianClassics(Source.Wikimedia),
    Landmarks(Source.Wikimedia),
    Animation(Source.Archive, query = "collection:animationandcartoons", genre = Regex("animat", RegexOption.IGNORE_CASE)),
    OpenMovies(Source.Blender, query = "creator:\"Blender Foundation\""),
    ClassicsNow(Source.Archive, query = "collection:feature_films", ranking = Ranking.Now),
    Popular(Source.Archive, query = "collection:feature_films", genre = Regex("")),
    Series(Source.Archive, series = true, query = "collection:classic_tv"),
    SciFi(Source.Archive, query = "collection:feature_films AND subject:(\"sci-fi\" OR \"science fiction\")", genre = Regex("science fiction", RegexOption.IGNORE_CASE)),
    Comedy(Source.Archive, query = "collection:feature_films AND subject:comedy", genre = Regex("comedy", RegexOption.IGNORE_CASE)),
    Mystery(Source.Archive, query = "collection:feature_films AND subject:(\"film noir\" OR mystery OR crime)", genre = Regex("noir|mystery|crime", RegexOption.IGNORE_CASE)),
    Western(Source.Archive, query = "collection:feature_films AND subject:western", genre = Regex("western", RegexOption.IGNORE_CASE)),
    Silent(Source.Archive, query = "collection:silent_films", genre = Regex("silent", RegexOption.IGNORE_CASE)),
}
