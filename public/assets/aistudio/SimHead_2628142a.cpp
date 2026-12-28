/*

SIMHEAD.CPP - Driver head simulation

Revision History:

12/14/99	KP	Initial Version

*/

#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "global.h"
#include "simhead.h"
#include "engine.h"
#include "flib.h"
#include "vector.h"
#include "vehicle.h"
#include "simmath.h"

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern float   deltaTime;
//static float  oldaccel = 0.0F;
//static float  oldbvel = 0.0F;

/////////////////////////////////////////////////////////////////////////////
//
// Locals
//
/////////////////////////////////////////////////////////////////////////////

// Transform the spherical coordinate to Cartesian coordinate
static inline CVector xformSpher2Cardi(float rho, float phi, float theta) {
	CVector cardPoint;

	cardPoint.x = rho * sin(3.1416F / 2.0F - phi) * sin(theta);
	cardPoint.z = -rho * sin(phi) * cos(theta);
	cardPoint.y = rho * cos(phi);

	return (cardPoint);
}

/////////////////////////////////////////////////////////////////////////////
//
// CDriverHead class
//
/////////////////////////////////////////////////////////////////////////////

CDriverHead::CDriverHead() {
	angAcc.zero();
	angVel.zero();
	angPos.zero();
	init();
}

CDriverHead::~CDriverHead() {
}

void CDriverHead::init() {
	inertia.x = 5.0F;		// driver body inertial
	inertia.y = 15.0F;		// driver body inertial
	inertia.z = 15.0F;		// driver body inertial
	mass = 20.0F;			// driver body mass
	length = 1.0F;			// driver body length

	weight = mass * GRAVITY;

	propoGain1 = 15.0F;
	propoGain2 = 100.0F;
	derivGain1 = 12.5F;
	derivGain2 = 250.0F;		
}

void	CDriverHead::sim(CVehicle *v) {

	if (v == NULL) return;

        // Set position for driverhead.
        CVector offset;
        offset.x = 0.0F;
        offset.y = -0.25F *(v->faxle.ltire.compression + v->faxle.rtire.compression
                        + v->raxle.ltire.compression + v->raxle.rtire.compression);
        offset.z = 0.0F;

        // scale the response.
        offset.y *= 0.03F;

        bPos = initBPos + offset;

        // Driver head dynamics equation : (theta)'' = (tau + N + disT)/J;
	CVector disT;
	CVector disF;
	disF.zero();

//        float accDiff = v->bacc.z - oldaccel;
//        disF.x = -10.0 * accDiff * accDiff * accDiff;

//        CVector temp;
//        temp = (v->faxle.ltire.ipos - v->faxle.ltire.last_ipos);
        
//        temp.x = oldbvel.x / deltaTime;
//        temp.y = oldbvel.y / deltaTime;
//        temp.z = oldbvel.z / deltaTime;
//       oldbvel = temp.length();
        
        float velDiff = v->bvel.z - oldbvel;
//        float velDiff = oldbvel;
        disF.x = -0.01F * velDiff * velDiff * velDiff;

        disF.y = 0.0F;
	disF.z = v->bacc.x * 1.0F;

        if (fabs(disF.x) >= 500.0F) {
		disF.x = disF.x < 0.0F ? -500.0F:500.0F;
	}
	if (fabs(disF.z) >= 75.0F) {
		disF.z = disF.z < 0.0F ? -75.0F:75.0F;
	}
                
        int numCount = 2;
        float deltaTime1 = deltaTime / float(numCount);
        for (int i = 0; i < numCount - 1 ; i++){
//              if (i > 3){
//                      disF.x = 0.0;
//                      disF.z = 0.0;
//              }

                disT.x = disF.x * (length * 0.3333F) * cos(angPos.x);
	        disT.y = 0.0F;
	        disT.z = disF.z * (length * 0.3333F) * cos(angPos.z);

                float integralGain1 = 0.0F;
                control.x = -derivGain1 * angVel.x - propoGain1 * angPos.x - integralGain1 * angPos.x * deltaTime
			        + weight * (length * 0.3333F) * sin(angPos.x);
	        control.y = 0.0F;
	        control.z = -derivGain2 * angVel.z - propoGain2 * angPos.z
	                        + weight * (length * 0.3333F) * sin(angPos.z);;

	        CVector nonLinearTerm;
	        nonLinearTerm.x = weight * (length * 0.3333F) * sin(angPos.x);
	        nonLinearTerm.y = 0.0F;
	        nonLinearTerm.z = weight * (length * 0.3333F) * sin(angPos.z);

	        angAcc.x = (control.x - nonLinearTerm.x + disT.x) / inertia.x;
	        angAcc.y = 0.0F;		//(control.y + nonLinearTerm.y + disF.y) / inertia.y;
	        angAcc.z = (control.z - nonLinearTerm.z + disF.z) / inertia.z;

//              angVel += angAcc * deltaTime;
//	        angPos += angVel * deltaTime;
                
                angVel += angAcc * deltaTime1;
        	angPos += angVel * deltaTime1;
        
//                if ((fabs(disF.x) <= 1.0F) || (fabs(v->smashForce) >= 0.0F)){
                if ((fabs(disF.x) <= 1.0F)){
                        angPos.x *= 0.85F;
                }
//                if ((fabs(disF.z) <= 1.0F)){
                        angPos.z *= 0.7F;
//                }

                
        }
//	// assuming direction is based direction of vehicle velocity.
//      if( v->bvel.z > 5.0 ) {
//	        angPos.y = -2.0 * atan(v->bvel.x / v->bvel.z);
//	}
//	else {
//	        angPos.y = 0.0;
//	}

	// assuming direction is based steering of vehicle.
        angPos.y = v->faxle.steering_angle;     // maximun 60 degree

        if (angPos.x >= 0.4363F){   //0.2618){        // 15 degree
                angPos.x = 0.4363F;
        }
        else if (angPos.x < -0.2618F){
                angPos.x = -0.2618F;
        }

        if (fabs(angPos.y) >= 0.4363F){  // 30 0.7854) {		//  60 degrees
	        angPos.y = angPos.y < 0.0F ? -0.4363F: 0.4363F;      //-0.7854:0.7854;
        }
	if (fabs(angPos.z) >= 0.4363F){  // 30 0.7854) {		// 60 degrees
	        angPos.z = angPos.z < 0.0F ? -0.4363F: 0.4363F;      //-0.7854:0.7854;
        }

	endPoint = xformSpher2Cardi(length, -angPos.x, -angPos.z);
//        oldaccel = v->bacc.z;
        oldbvel = v->bvel.z;
}
