package eu.europa.ec.businesslogic.config

class ConfigLogicImpl(override val environmentConfig: EnvironmentConfig) : ConfigLogic


interface LogConfig {

    /**
     * Whether logs are printed to logcat.
     */
    val isLogcatEnabled: Boolean

    /**
     * Whether logs are written to file, from where the debug menu can export them.
     */
    val isLogWriterEnabled: Boolean

    /**
     * Whether the last minutes of logs are kept in memory, so the user can send them as a
     * diagnostic report from an error dialog. Independent of the two local outputs above.
     */
    val isRecentLogsBufferEnabled: Boolean

}

/**
 * The local outputs are off by default, the recent logs buffer is on in every flavor.
 */
class LogConfigImpl(
    override val isLogcatEnabled: Boolean = false,
    override val isLogWriterEnabled: Boolean = false,
    override val isRecentLogsBufferEnabled: Boolean = true,
) : LogConfig
