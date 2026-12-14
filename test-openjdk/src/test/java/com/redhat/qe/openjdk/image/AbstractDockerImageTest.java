package com.redhat.qe.openjdk.image;



import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.assertj.core.api.Assertions;

import com.redhat.qe.openjdk.OpenJDKTestConfig;
import com.redhat.qe.openjdk.OpenJDKTestParent;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import cz.xtf.core.openshift.OpenShift;
import cz.xtf.core.openshift.OpenShifts;
import cz.xtf.testhelpers.image.ImageContent;
import cz.xtf.junit5.model.DockerImageMetadata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public abstract class AbstractDockerImageTest extends OpenJDKTestParent {
	public static final String JBOSS_PRODUCT = "org.jboss.product";
	public static final String JBOSS_PRODUCT_VERSION = "org.jboss.product.version";
	public static final String JBOSS_PRODUCT_JDK_VERSION = "org.jboss.product.openjdk.version";
	private static final Logger LOGGER = LoggerFactory.getLogger(DockerImageTest.class);

	public static final String[] DEFAULT_JAVA_8_UTILITIES = new String[]{
			"alt-java", "appletviewer", "clhsdb", "extcheck",
			"hsdb", "idlj", "jar", "jarsigner", "java",
			"java-rmi.cgi", "javac", "javadoc", "javah",
			"javap", "jcmd", "jconsole", "jdb",
			"jdeps", "jfr", "jhat", "jinfo", "jjs",
			"jmap", "jps", "jrunscript", "jsadebugd",
			"jstack", "jstat", "jstatd", "keytool",
			"native2ascii", "orbd", "pack200", "policytool",
			"rmic", "rmid", "rmiregistry", "schemagen",
			"serialver", "servertool", "tnameserv",
			"unpack200", "wsgen", "wsimport", "xjc"
	};
	public static final String[] DEFAULT_JAVA_8_UTILITIES_S390X = Arrays.stream(DEFAULT_JAVA_8_UTILITIES)
			.filter(item -> !item.equals("jfr"))
			.toArray(String[]::new);
	public static final String[] DEFAULT_JAVA_11_UTILITIES = new String[]{
			"alt-java", "jaotc", "jar", "jarsigner", "java",
			"javac", "javadoc", "javap", "jcmd", "jconsole",
			"jdb", "jdeprscan", "jdeps", "jfr", "jhsdb",
			"jimage", "jinfo", "jjs", "jlink", "jmap",
			"jmod", "jps", "jrunscript", "jshell", "jstack",
			"jstat", "jstatd", "keytool", "pack200", "rmic",
			"rmid", "rmiregistry", "serialver", "unpack200"
	};
	public static final String[] DEFAULT_JAVA_17_UTILITIES = new String[]{
			"alt-java", "jar", "jarsigner", "java", "javac",
			"javadoc", "javap", "jcmd", "jconsole", "jdb",
			"jdeprscan", "jdeps", "jfr", "jhsdb", "jimage",
			"jinfo", "jlink", "jmap", "jmod", "jpackage",
			"jps", "jrunscript", "jshell", "jstack", "jstat",
			"jstatd", "keytool", "rmiregistry", "serialver"
	};
	public static final String[] DEFAULT_JAVA_17_UTILITIES_S390X = Arrays.stream(DEFAULT_JAVA_17_UTILITIES)
			.filter(item -> !item.equals("jhsdb"))
			.toArray(String[]::new);
	public static final String[] DEFAULT_JAVA_21_UTILITIES = new String[]{
			"alt-java", "jarsigner", "javac", "javap", "jconsole",
			"jdeprscan", "jfr", "jimage", "jlink", "jmod", "jps",
			"jshell", "jstat", "jwebserver", "rmiregistry", "jar",
			"java", "javadoc", "jcmd", "jdb", "jdeps", "jhsdb",
			"jinfo", "jmap", "jpackage", "jrunscript", "jstack",
			"jstatd", "keytool", "serialver"
	};
	public static final String[] DEFAULT_JAVA_21_UTILITIES_S390X = Arrays.stream(DEFAULT_JAVA_21_UTILITIES)
			.filter(item -> !item.equals("jhsdb"))
			.toArray(String[]::new);
	public static final String[] DEFAULT_JAVA_25_UTILITIES = new String[]{
			"alt-java", "jarsigner", "javac", "javap", "jconsole",
			"jdeprscan", "jfr", "jimage", "jlink", "jmod", "jps",
			"jshell", "jstat", "jwebserver", "rmiregistry", "jar",
			"java", "javadoc", "jcmd", "jdb", "jdeps", "jhsdb",
			"jinfo", "jmap", "jpackage", "jrunscript", "jstack",
			"jstatd", "keytool", "serialver"
	};
	public static final String[] DEFAULT_JAVA_25_UTILITIES_S390X = Arrays.stream(DEFAULT_JAVA_25_UTILITIES)
			.filter(item -> !item.equals("jhsdb"))
			.toArray(String[]::new);
	public static final String RED_HAT_RELEASE_KEY_2 = "199e2f91fd431d51";

	protected static final OpenShift openShift = OpenShifts.master();

	protected static DockerImageMetadata metadata;
	protected static ImageContent content;

	@BeforeAll
	public static void cleanNamespace() {
		openShift.clean().waitFor();
	}

	/** What rpm prints for a signature tag that is not present on the package. */
	private static final String NO_RPM_SIGNATURE = "(none)";

	/**
	 * Lists the installed RPMs together with their signature.
	 *
	 * <p>
	 * {@link ImageContent#rpms()} parses {@code rpm -qa --info} line by line, which no longer works on
	 * RHEL 10: its rpm prints an empty {@code Signature   :} header followed by the actual signatures
	 * on continuation lines, so every package ends up looking unsigned. Query the tags directly
	 * instead - the format is identical on UBI 8, 9 and 10.
	 *
	 * <p>
	 * A package carries its signature in exactly one of two tags, never in both: {@code SIGPGP} (the
	 * older whole-file signature) or {@code RSAHEADER} (the header-only signature). Both UBI 8 and
	 * UBI 9 already mix the two, UBI 10 just shifts the ratio further towards {@code RSAHEADER}, so
	 * read both tags and keep whichever one is set.
	 */
	private static List<ImageContent.RpmPackage> installedRpms() {
		return content.shell()
				.executeWithBash("rpm -qa --qf '%{NAME}|%{VERSION}|%{RELEASE}|%{SIGPGP:pgpsig}|%{RSAHEADER:pgpsig}\\n'")
				.getOutputAsList().stream()
				.map(line -> line.split("\\|", -1))
				.filter(parts -> parts.length == 5)
				.map(parts -> new ImageContent.RpmPackage(parts[0], parts[1], parts[2],
						NO_RPM_SIGNATURE.equals(parts[3]) ? parts[4] : parts[3]))
				.collect(Collectors.toList());
	}

	@Test
	public void packageSigningTest() {
		// https://access.redhat.com/security/team/key
		List<ImageContent.RpmPackage> unsignedRpms = installedRpms().stream().filter(rpm -> !rpm.getSignature().endsWith(RED_HAT_RELEASE_KEY_2)).collect(Collectors.toList());

		if(unsignedRpms.size() > 0) {
			List<String> unsignedNvrs = unsignedRpms.stream().map(x -> x.getName() + "-" + x.getVersion() + "-" + x.getRelease()).collect(Collectors.toList());
			if (OpenJDKTestConfig.isRHEL10()) {
				// UBI 10 ships a third key on top of the ones known from UBI 9.
				Assertions.assertThat(unsignedNvrs)
						.containsExactlyInAnyOrder("gpg-pubkey-05707a62-68e6a1f3", "gpg-pubkey-5a6340b3-6229229e",
								ImageContent.RED_HAT_RELEASE_KEY_2_RPM);
			} else if (OpenJDKTestConfig.isRHEL9()){
				Assertions.assertThat(unsignedRpms).hasSize(2);
				Assertions.assertThat(unsignedNvrs)
						.containsExactlyInAnyOrder("gpg-pubkey-5a6340b3-6229229e", ImageContent.RED_HAT_RELEASE_KEY_2_RPM);
			}
			else if (OpenJDKTestConfig.isRHEL8()) {
				Assertions.assertThat(unsignedRpms).hasSize(2);
				Assertions.assertThat(unsignedNvrs)
						.containsExactlyInAnyOrder("gpg-pubkey-d4082792-5b32db75", ImageContent.RED_HAT_RELEASE_KEY_2_RPM);
			} else {
				Assertions.assertThat(unsignedRpms).hasSize(2);
				Assertions.assertThat(unsignedNvrs)
						.containsExactlyInAnyOrder(ImageContent.RED_HAT_AUXILIARY_KEY_RPM, ImageContent.RED_HAT_RELEASE_KEY_2_RPM);
			}
		}
	}

	/** The only repository file a released UBI-based image is meant to expose. */
	private static final String UBI_REPO = "ubi.repo";

	/**
	 * Empty leftover of a Brew/OSBS build: subscription-manager creates it while enabling the repos
	 * the JDK is installed from, and is itself removed afterwards. It is owned by no package, is
	 * zero bytes, and is therefore optional - Konflux builds do not run subscription-manager at all,
	 * so they simply do not have it. Its presence is a property of the build pipeline, not of the
	 * RHEL version.
	 */
	private static final String REDHAT_REPO = "redhat.repo";

	@Test
	public void illegalRepositoriesTest() {
		if (OpenJDKTestConfig.isRHEL8() || OpenJDKTestConfig.isRHEL9() || OpenJDKTestConfig.isRHEL10()) {
			LOGGER.info("DockerImageTest:illegalRepositoriesTest::This test is checking against a UBI-based image." );
			// The image has to expose ubi.repo and must not leak any repository beyond the known-good
			// set, but redhat.repo is allowed rather than required - see REDHAT_REPO.
			Assertions.assertThat(content.listDirContent("/etc/yum.repos.d/"))
					.contains(UBI_REPO)
					.isSubsetOf(UBI_REPO, REDHAT_REPO);
		} else {
			LOGGER.info("DockerImageTest:illegalRepositoriesTest::This test is checking against a Rhel7-based image." );
			Assertions.assertThat(content.listDirContent("/etc/yum.repos.d/")).isEmpty();
		}
	}

	@Test
	public void javaUtilitiesTest() {
		// This should only be called for an unsupported JDK. Every other version should be handled in the DockerImageTest file.
		Assertions.assertThat(content.listDirContent("$JAVA_HOME/bin")).contains("NOTSUPPORTED");
	}

	@Test
	public abstract void javaVersionTest();

}
