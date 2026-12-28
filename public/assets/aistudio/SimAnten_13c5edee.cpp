/*

SIMANTEN.CPP - Whip antenna simulation

Revision History:

12/14/99	KP	Initial Version

*/

#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "global.h"
#include "simanten.h"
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
// CAntenna class
//
/////////////////////////////////////////////////////////////////////////////

CAntenna::CAntenna() {
	angAcc.zero();
	angVel.zero();
	angPos.zero();
	init();
}

CAntenna::~CAntenna() {
}

void	CAntenna::init() {
	inertia.x = 4.0F;//20.0;			// antenna inertial about x-axis
	inertia.y = 0.0F;			// antenna inertial about y-axis
	inertia.z = 4.0F; //20.0;			// antenna inertial about z-axis
	mass = 1.0;//4.0;				// antenna mass
//	length = 0.50F * (MAX_ANT_POINTS - 1);	// antenna length
	length = 1.0F * (MAX_ANT_POINTS - 1);	// antenna length
	pointCount = MAX_ANT_POINTS;

//	springCoeffx = 3000.0;
//	dampingCoeffx = sqrt(300.0);
//	springCoeffz = 3000.0;
//	dampingCoeffz = sqrt(300.0);
	springCoeffx = 500.0F;
	dampingCoeffx = sqrt(300.0F);
	springCoeffz = 500.0F;
	dampingCoeffz = sqrt(300.0F);

}

void	CAntenna::sim(CVehicle *v) {

	if (v == NULL) return;

	// Check if antenna is used on this truck

	if (bPos.y <= 0.0F) return;

	// Antena dynamics equation : (theta)'' = (-kp * theta - Kd * theta' + disT + aeroT)/J;
	CVector disF;

	disF.x = v->bacc.x * 1.0F;
	disF.y = 0.0F;
	disF.z = v->bacc.z * 1.0F;

	if (fabs(disF.x) >= 1000.0F) {
		disF.x = disF.x < 0.0F ? -800.0F:800.0F;
	}
	if (fabs(disF.z) >= 1000.0F) {
		disF.z = disF.z < 0.0F ? -800.0F:800.0F;
	}

        refAngPos.z = 0.0F; //40.0 * 3.1416 / 180;
        refAngPos.x = 0.0F;
        refAngPos.x = 0.0F;

        CVector errorAng = angPos - refAngPos;

        CVector disT;
	disT.x = disF.x * (0.5F * length) + mass * GRAVITY * length * sin(errorAng.x);
	disT.y = 0.0F;
	disT.z = disF.z * (0.5F * length) + mass * GRAVITY * length * sin(errorAng.z);

	CVector aeroT;
        float Kdrag = 0.005F;
        if (v->bvel.x >= 0.0F){
                aeroT.x = 0.5F * Kdrag * length * v->bvel.x * v->bvel.x;
        }
        else {
                aeroT.x = -0.5F * Kdrag * length * v->bvel.x * v->bvel.x;
        }
        if (v->bvel.z >= 0.0F){
                aeroT.z = 0.5F * Kdrag * length * v->bvel.z * v->bvel.z;
        }
        else {
                aeroT.z = -0.5F * Kdrag * length * v->bvel.z * v->bvel.z;
        }
        aeroT.y = 0.0F;
//      aeroT.z = 0.5F * Kdrag * length * v->bvel.z * v->bvel.z;

        angAcc.x = (-springCoeffx * errorAng.x - dampingCoeffx * angVel.x + disT.x + aeroT.x) / inertia.x;
	angAcc.y = 0.0F;
	angAcc.z = (-springCoeffz * errorAng.z - dampingCoeffz * angVel.z + disT.z + aeroT.z) / inertia.z;

	angVel += angAcc * deltaTime;

        errorAng += angVel * deltaTime;

	// constraint the error
        if (fabs(errorAng.x >= 40.0F * 3.1416F / 180.0F)) {
		errorAng.x  = errorAng.x  < 0.0F ? -40.0F * 3.1416F / 180.0F:40.0F * 3.1416F / 180.0F;
	}
	if (fabs(errorAng.z >= 40.0F * 3.1416F / 180.0F)) {
		errorAng.z  = errorAng.z  < 0.0F ? -40.0F * 3.1416F / 180.0F:40.0F * 3.1416F / 180.0F;
	}

//      if (errorAng.z > 40.0 * 3.1416 / 180) {
//              errorAng.z = 40.0 * 3.1416 / 180; 
//      }
 
        angPos = refAngPos + errorAng;

        baseAngle();
	linkPos();

}

void	CAntenna::linkPos() {

	float linkLength = length / (MAX_ANT_POINTS - 1);

//	pointList[0] = xformSpher2Cardi( 0.0, 3.1416 / 2.0 , 0.0);
        pointList[0].x = 0.0F;
        pointList[0].y = 0.0F;
        pointList[0].z = 0.0F;

	for (int i = 1; i < pointCount; i++) {
//		float angleGain = 1.0 + 0.3 * i;
		float angleGain = 1.0F + 0.2F * i;
		pointList[i] = pointList[i - 1] + xformSpher2Cardi(linkLength, angleGain * linkAngle.z, angleGain * linkAngle.x);
//		midPointList[i - 1] = 0.5 * (pointList[i] + pointList[i - 1]);

//		orientList[i - 1].x = 1.5708 - acos((pointList[i].x - pointList[i - 1].x) / (linkLength));
//		orientList[i - 1].y = 0.0;
//		orientList[i - 1].z = asin((pointList[i].x - pointList[i - 1].x) / (linkLength));
		orientList[i - 1].x = -angleGain * linkAngle.z;
		orientList[i - 1].y = 0.0F;
		orientList[i - 1].z = -angleGain * linkAngle.x;
	}
}

// This function assuming that the angle for each links are the same.
// i.e. theta1 = theta2 = ... = theta(n).

void	CAntenna::baseAngle() {
	int	angleCount[MAX_ANT_POINTS - 1];
	float	sumAngle;

	angleCount[0] = 1;
	sumAngle = angleCount[0];

	for (int i = 1; i < pointCount - 1; i++) {
		angleCount[i] = angleCount[i - 1];
		sumAngle += angleCount[i];
	}

	// Assuming that angle between the last link and end point vector is same with
	// the last link and end point vector.

	linkAngle.x = 2.0F * angPos.x / sumAngle;
	linkAngle.y = 0.0F;//2.0 * angPos.y / sumAngle;
	linkAngle.z = 2.0F * angPos.z / sumAngle;
}
