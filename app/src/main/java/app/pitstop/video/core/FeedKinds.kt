package app.pitstop.video.core

/**
 * What a platform feed opens to and how playing from it queues, the same on the car screen and in the
 * media library (Android Auto's media app, Assistant).
 */
enum class FeedKind {
    /** The followed creators themselves; each opens their videos ([CREATOR_FEED_PREFIX] feeds). */
    SAVED_CREATORS,
    /** The latest uploads of every followed creator, mixed ([followedWorks]); played in its order. */
    FOLLOWED_WORKS,
    /** Followed live rooms ([LiveFollow.FEED]). */
    LIVE_FOLLOWING,
    /** An ordered collection of the user's (favourites, liked, a chart): the list is the queue, blocked items kept. */
    COLLECTION,
    /** A following feed or a creator's videos ([playsInOrder]): the list is the queue, page after page. */
    IN_ORDER,
    /** Recommended, popular ...: playing queues the platform's recommendations ([VideoSource.related]). */
    DISCOVERY,
}

fun VideoSource.feedKind(feed: Feed): FeedKind = when {
    feed.key == SAVED_CREATORS_FEED -> FeedKind.SAVED_CREATORS
    feed.key == FOLLOWED_WORKS_FEED -> FeedKind.FOLLOWED_WORKS
    feed.key == LiveFollow.FEED -> FeedKind.LIVE_FOLLOWING
    isPlaylistFeed(feed) -> FeedKind.COLLECTION
    playsInOrder(feed) -> FeedKind.IN_ORDER
    else -> FeedKind.DISCOVERY
}
