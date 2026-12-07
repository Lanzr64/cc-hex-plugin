package dev.lz.cchexplugin;

import at.petrak.hexcasting.api.HexAPI;
import at.petrak.hexcasting.api.casting.eval.CastResult;
import at.petrak.hexcasting.api.casting.eval.ExecutionClientView;
import at.petrak.hexcasting.api.casting.eval.env.PlayerBasedCastEnv;
import at.petrak.hexcasting.api.casting.eval.env.StaffCastEnv;
import at.petrak.hexcasting.api.casting.eval.sideeffects.OperatorSideEffect;
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM;
import at.petrak.hexcasting.api.casting.iota.Iota;
import at.petrak.hexcasting.api.casting.iota.ListIota;
import at.petrak.hexcasting.api.pigment.FrozenPigment;
import dan200.computercraft.api.lua.LuaException;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

final class PocketCastEnv extends PlayerBasedCastEnv {
    private static final Method STAFF_MEDIA_WITH_SIMULATION = findStaffMediaWithSimulation();

    private final StaffCastEnv staffMedia;
    private String failure;

    private PocketCastEnv(ServerPlayer player, InteractionHand hand) {
        super(player, hand);
        staffMedia = new StaffCastEnv(player, hand) {
            @Override
            protected boolean canOvercast() {
                // Some pre-releases omit the advancement checked by the native casting environment.
                var advancements = player.serverLevel().getServer().getAdvancements();
                return advancements.getAdvancement(HexAPI.modLoc("y_u_no_cast_angy")) != null && super.canOvercast();
            }
        };
    }

    static Object[] cast(ServerPlayer player, InteractionHand hand, Object value) throws LuaException {
        if (player.isSpectator()) return new Object[] { false, "spectator_cannot_cast" };
        if (!(IotaLuaCodec.fromLua(value, player.serverLevel()) instanceof ListIota spell))
            return new Object[] { false, "expected_spell_list" };
        List<Iota> instructions = new ArrayList<>();
        spell.getList().forEach(instructions::add);
        if (instructions.isEmpty()) return new Object[] { false, "empty_spell" };

        PocketCastEnv env = new PocketCastEnv(player, hand);
        ExecutionClientView result = CastingVM.empty(env).queueExecuteAndWrapIotas(instructions, player.serverLevel());
        if (env.failure != null) return new Object[] { false, env.failure };
        if (!result.getResolutionType().getSuccess()) return new Object[] { false, "mishap" };
        return new Object[] { true };
    }

    @Override
    public void postExecution(CastResult result) {
        super.postExecution(result);
        for (OperatorSideEffect effect : result.getSideEffects()) {
            if (effect instanceof OperatorSideEffect.DoMishap) failure = "mishap";
            if (effect instanceof OperatorSideEffect.RequiredEnlightenment) failure = "requires_enlightenment";
        }
    }

    @Override
    public InteractionHand getCastingHand() {
        return castingHand;
    }

    @Override
    public FrozenPigment getPigment() {
        return staffMedia.getPigment();
    }

    @Override
    public long extractMediaEnvironment(long cost) {
        long remaining = staffMedia.extractMediaEnvironment(cost);
        if (remaining > 0) failure = "insufficient_media";
        return remaining;
    }

    // Hex Casting 0.11.4 calls the overload with simulation. The build dependency predates it.
    public long extractMediaEnvironment(long cost, boolean simulate) {
        try {
            long remaining = (long) STAFF_MEDIA_WITH_SIMULATION.invoke(staffMedia, cost, simulate);
            if (!simulate && remaining > 0) failure = "insufficient_media";
            return remaining;
        } catch (IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Could not apply Hex Casting's media rules", ex);
        }
    }

    private static Method findStaffMediaWithSimulation() {
        try {
            return StaffCastEnv.class.getMethod("extractMediaEnvironment", long.class, boolean.class);
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }
}
