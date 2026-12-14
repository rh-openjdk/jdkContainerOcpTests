package com.redhat.qe.openjdk.util;

import java.util.regex.Pattern;

import cz.xtf.core.image.Image;

/**
 * Wrapper around XTF's {@link Image} which keeps the pull spec untouched, but reports
 * OpenShift-safe values for the parts that XTF turns into OpenShift resource names.
 *
 * <p>
 * XTF parses a pull spec by splitting on {@code /} and {@code :} into registry / user / repo / tag,
 * and then derives object names from the <em>repo</em> and the <em>major tag</em>. The most visible
 * consumer is {@code cz.xtf.junit5.model.DockerImageMetadata}, which creates a throw-away
 * ImageStream named {@code <repo>-<random>} in order to read the image metadata.
 *
 * <p>
 * That assumes a three-segment, tag-referenced pull spec. Konflux builds are neither: they live
 * under a nested namespace and are referenced by digest, e.g.
 *
 * <pre>
 * quay.io/redhat-user-workloads/openjdk-tenant/openjdk-25-ubi10-container@sha256:46850a...
 * </pre>
 *
 * which XTF parses as
 *
 * <pre>
 * registry = quay.io
 * user     = redhat-user-workloads
 * repo     = openjdk-tenant/openjdk-25-ubi10-container@sha256
 * tag      = 46850a...                                        (the bare digest)
 * </pre>
 *
 * The ImageStream name derived from that repo contains {@code /} and {@code @} and is rejected by
 * the API server:
 *
 * <pre>
 * ImageStream.image.openshift.io "openjdk-tenant/openjdk-25-ubi10-container@sha256-gnzdi"
 *   is invalid: metadata.name: Invalid value: ...: may not contain '/'
 * </pre>
 *
 * <p>
 * Note that dropping the digest in favour of a Konflux tag does <em>not</em> help - the nested
 * namespace alone already puts a {@code /} into the repo.
 *
 * <p>
 * This wrapper reports {@code openjdk-25-ubi10-container} as the repo and a short digest prefix as
 * the major tag, while {@link #getUrl()} still returns the original, unmodified pull spec, so the
 * image is still pulled by digest. For conventional pull specs
 * ({@code registry.access.redhat.com/ubi8/openjdk-8:1.19-4},
 * {@code brew.registry.redhat.io/rh-osbs/ubi9-openjdk-17:1.24-2.1777302152}) every accessor is
 * unchanged, so wrapping is a no-op there.
 */
public class OpenShiftSafeImage extends Image {

	/** {@code DockerImageMetadata} appends {@code -xxxxx}; leave room below the 63 char label limit. */
	private static final int MAX_REPO_LENGTH = 40;

	/** How many leading characters of a digest to use as an ImageStream tag name. */
	private static final int DIGEST_TAG_LENGTH = 12;

	private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{32,}");

	private final String safeRepo;
	private final String safeMajorTag;

	private OpenShiftSafeImage(final Image delegate) {
		// Rebuild from the original parts so that getUrl() reproduces the original pull spec verbatim.
		super(delegate.getRegistry(), delegate.getUser(), delegate.getRepo(), delegate.getTag());
		this.safeRepo = safeRepo(delegate.getRepo());
		this.safeMajorTag = safeMajorTag(delegate.getTag(), super.getMajorTag());
	}

	/**
	 * Wraps the given image so that names derived from it are legal OpenShift object names.
	 *
	 * @param image image to wrap, may be {@code null}
	 * @return the wrapped image, or {@code null} if {@code image} was {@code null}
	 */
	public static Image of(final Image image) {
		if (image == null || image instanceof OpenShiftSafeImage) {
			return image;
		}
		return new OpenShiftSafeImage(image);
	}

	@Override
	public String getRepo() {
		return safeRepo;
	}

	@Override
	public String getMajorTag() {
		return safeMajorTag;
	}

	/**
	 * Reduces a repo to its last path segment with the {@code @sha256} leftover removed, and forces
	 * the result into a DNS-1123 label.
	 */
	static String safeRepo(final String repo) {
		String name = repo == null ? "" : repo;

		final int at = name.indexOf('@');
		if (at >= 0) {
			name = name.substring(0, at);
		}
		name = name.substring(name.lastIndexOf('/') + 1);

		name = name.toLowerCase().replaceAll("[^a-z0-9]+", "-");
		if (name.length() > MAX_REPO_LENGTH) {
			name = name.substring(0, MAX_REPO_LENGTH);
		}
		name = trimDashes(name);

		return name.isEmpty() ? "image-under-test" : name;
	}

	/**
	 * A digest-pinned pull spec makes the whole 64 character digest the "tag". Use a short prefix
	 * instead - {@code DockerImageMetadata}'s fail-fast check matches the status tag with
	 * {@code image.getTag().startsWith(statusTag)}, so a prefix keeps that working.
	 */
	static String safeMajorTag(final String tag, final String majorTag) {
		if (tag != null && DIGEST.matcher(tag).matches()) {
			return tag.substring(0, DIGEST_TAG_LENGTH);
		}
		return majorTag;
	}

	private static String trimDashes(final String value) {
		int start = 0;
		int end = value.length();
		while (start < end && value.charAt(start) == '-') {
			start++;
		}
		while (end > start && value.charAt(end - 1) == '-') {
			end--;
		}
		return value.substring(start, end);
	}
}
