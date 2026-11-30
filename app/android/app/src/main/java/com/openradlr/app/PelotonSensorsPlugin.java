package com.openradlr.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.List;

/** Subscribes to the local Peloton service. No trainer control calls are made. */
@CapacitorPlugin(name = "PelotonSensors")
public class PelotonSensorsPlugin extends Plugin {
    private static final String SERVICE = "com.onepeloton.affernetservice";
    private final List<Subscription> subscriptions = new ArrayList<>();
    private Subscription source;

    @PluginMethod
    public void start(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            stopSubscriptions();
            subscribe("IV1Interface", "IV1Callback", 1, 2);
            subscribe("IBikeInterface", "IBikeCallback", 15, 16);
            if (subscriptions.isEmpty()) call.reject("Local Peloton sensor service unavailable");
            else call.resolve();
        });
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            stopSubscriptions();
            call.resolve();
        });
    }

    @Override
    protected void handleOnDestroy() {
        stopSubscriptions();
    }

    private void subscribe(String service, String callback, int register, int unregister) {
        Subscription subscription = new Subscription(service, callback, register, unregister);
        try {
            if (getContext().bindService(new Intent(subscription.descriptor).setPackage(SERVICE),
                    subscription, Context.BIND_AUTO_CREATE)) subscriptions.add(subscription);
        } catch (SecurityException ignored) {
            // This interface is unavailable on this firmware.
        }
    }

    private void stopSubscriptions() {
        source = null;
        for (Subscription subscription : subscriptions) {
            subscription.updateCallback(subscription.unregister);
            getContext().unbindService(subscription);
        }
        subscriptions.clear();
    }

    private void publish(Subscription subscription, JSObject reading) {
        if (!subscriptions.contains(subscription) || (source != null && source != subscription)) return;
        source = subscription;
        notifyListeners("reading", reading);
    }

    private final class Subscription implements ServiceConnection {
        private final String descriptor;
        private final int register;
        private final int unregister;
        private IBinder remote;

        private final Binder callback;

        Subscription(String service, String callbackName, int register, int unregister) {
            descriptor = SERVICE + "." + service;
            this.register = register;
            this.unregister = unregister;
            String callbackDescriptor = SERVICE + "." + callbackName;
            callback = new Binder() {
                {
                    attachInterface(null, callbackDescriptor);
                }

                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                        throws RemoteException {
                    if (code != IBinder.FIRST_CALL_TRANSACTION) {
                        return super.onTransact(code, data, reply, flags);
                    }
                    data.enforceInterface(callbackDescriptor);
                    // Nullable BikeData parcelable. Only the front of the frame is needed.
                    if (data.readInt() == 0 || data.dataAvail() < 36) return true;
                    long cadence = data.readLong();
                    double power = data.readLong() / 100.0;
                    data.readLong(); // stepper position
                    data.readLong(); // load cell reading
                    int resistance = data.readInt();
                    if (cadence < 0 || cadence > 250 || power < 0 || power > 4000
                            || resistance < 0 || resistance > 100) return true;
                    JSObject reading = new JSObject();
                    reading.put("cadence", cadence);
                    reading.put("power", power);
                    reading.put("resistance", resistance);
                    getActivity().runOnUiThread(() -> publish(Subscription.this, reading));
                    return true;
                }
            };
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            remote = binder;
            updateCallback(register);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            if (source == this) source = null;
        }

        private void updateCallback(int transaction) {
            if (remote == null) return;
            Parcel request = Parcel.obtain();
            Parcel response = Parcel.obtain();
            try {
                request.writeInterfaceToken(descriptor);
                request.writeStrongBinder(callback);
                request.writeString(getContext().getPackageName());
                if (remote.transact(transaction, request, response, 0)) response.readException();
            } catch (RemoteException | RuntimeException ignored) {
                // The other interface can still provide readings.
            } finally {
                response.recycle();
                request.recycle();
            }
        }
    }
}
