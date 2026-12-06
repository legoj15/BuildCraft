package buildcraft.api.transport.pipe;

public interface IFlowPowerLike {
    /** Makes this pipe reconfigure itself, possibly due to the addition of new modules. */
    void reconfigure();

    /** True while this pipe is switched off and hands no power on (an iron or diamond limiter at its off level). */
    default boolean isTransferDisabled() {
        return false;
    }
}

